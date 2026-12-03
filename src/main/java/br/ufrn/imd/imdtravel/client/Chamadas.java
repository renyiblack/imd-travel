package br.ufrn.imd.imdtravel.client;

import br.ufrn.imd.imdtravel.prazo.ChamadaNaoIniciadaException;
import br.ufrn.imd.imdtravel.prazo.ParametrosPrazo;
import br.ufrn.imd.imdtravel.prazo.Prazo;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Executa uma chamada a uma dependência dentro do prazo da compra e do disjuntor da dependência.
 *
 * Antes: calcula o timeout pelo prazo restante e não inicia a chamada se ele não comportar o
 * mínimo exigido; depois pede licença ao disjuntor (aberto: não inicia, {@link DisjuntorAbertoException}).
 * Depois: converte qualquer falha de E/S ou de resposta em {@link FalhaDependenciaException}, já
 * classificada, e informa o resultado ao disjuntor. As exceções lançadas pelos tratadores de status
 * (404, 409) passam sem mudança, como na Parte 1.
 *
 * O que conta como falha no disjuntor: ENVIADA_SEM_RESPOSTA, NAO_ENVIADA e RESPOSTA_COM_ERRO
 * (status 5xx ou corpo ilegível), além da resposta que o chamador declarar inválida (taxa rejeitada).
 * Não contam: 404 e 409 (respostas do negócio) e a chamada não iniciada por falta de prazo ou pelo
 * próprio disjuntor (ela nem chega a pedir licença ou não a recebe).
 */
@Component
public class Chamadas {

    private static final Logger log = LoggerFactory.getLogger(Chamadas.class);

    private final ParametrosPrazo parametros;
    private final Disjuntores disjuntores;

    public Chamadas(ParametrosPrazo parametros, Disjuntores disjuntores) {
        this.parametros = parametros;
        this.disjuntores = disjuntores;
    }

    /**
     * Quanto falta (ms) para o disjuntor desta chamada admitir o teste; 0 se não estiver aberto.
     * Trabalho em segundo plano (refresh, preenchimento, worker do bônus) usa isto para nem tentar.
     */
    public long esperaAteTeste(String dependencia, String operacao) {
        return disjuntores.esperaAteTeste(Disjuntores.nome(dependencia, operacao));
    }

    public <T> T executar(Prazo prazo, String dependencia, String operacao,
                          long proprioMs, long minimoMs, Supplier<T> chamada) {
        return executar(prazo, dependencia, operacao, proprioMs, minimoMs, chamada, resposta -> false);
    }

    /** @param respostaInvalida resposta recebida que conta como falha no disjuntor (ex.: taxa rejeitada) */
    public <T> T executar(Prazo prazo, String dependencia, String operacao,
                          long proprioMs, long minimoMs, Supplier<T> chamada, Predicate<T> respostaInvalida) {
        long timeoutMs;
        try {
            timeoutMs = prazo.timeoutPara(proprioMs, parametros.margemMs(), minimoMs);
        } catch (ChamadaNaoIniciadaException e) {
            log.atWarn().setMessage(e.restanteMs() <= 0 ? "prazo.esgotado" : "chamada.nao_iniciada")
                    .addKeyValue("dep", dependencia)
                    .addKeyValue("op", operacao)
                    .addKeyValue("restanteMs", e.restanteMs())
                    .addKeyValue("minimoMs", e.minimoMs())
                    .log();
            throw new FalhaDependenciaException(dependencia, operacao, TipoFalha.NAO_ENVIADA, e.getMessage(), e);
        }

        CircuitBreaker disjuntor = disjuntores.para(dependencia, operacao);
        if (!disjuntor.tryAcquirePermission()) {
            long espera = disjuntores.esperaAteTeste(disjuntor.getName());
            log.atInfo().setMessage("disjuntor.chamada_recusada")
                    .addKeyValue("disjuntor", disjuntor.getName())
                    .addKeyValue("estado", Disjuntores.estado(disjuntor.getState()))
                    .addKeyValue("dep", dependencia)
                    .addKeyValue("op", operacao)
                    .addKeyValue("esperaMs", espera)
                    .log();
            throw new DisjuntorAbertoException(dependencia, operacao, disjuntor.getName(), espera);
        }

        TimeoutPorChamadaRequestFactory.definir(Duration.ofMillis(timeoutMs));
        long inicio = System.nanoTime();
        boolean informado = false;
        try {
            T resposta = chamada.get();
            if (respostaInvalida.test(resposta)) {
                disjuntor.onError(System.nanoTime() - inicio, TimeUnit.NANOSECONDS,
                        new IllegalStateException("resposta inválida"));
            } else {
                disjuntor.onSuccess(System.nanoTime() - inicio, TimeUnit.NANOSECONDS);
            }
            informado = true;
            return resposta;
        } catch (RestClientException | CancellationException e) {
            // CancellationException: o TimeoutHandler do Spring cancelou a requisição no timeout
            // e ela sai sem ser embrulhada em ResourceAccessException.
            disjuntor.onError(System.nanoTime() - inicio, TimeUnit.NANOSECONDS, e);
            informado = true;
            TipoFalha tipo = TipoFalha.classificar(e);
            String detalhe = detalhe(e, tipo, timeoutMs);
            registrarTimeout(e, prazo, dependencia, operacao, proprioMs, timeoutMs);
            throw new FalhaDependenciaException(dependencia, operacao, tipo, detalhe, e);
        } catch (RuntimeException e) {
            // 404/409 traduzidos pelos tratadores de status: a dependência respondeu normalmente.
            disjuntor.onSuccess(System.nanoTime() - inicio, TimeUnit.NANOSECONDS);
            informado = true;
            throw e;
        } finally {
            if (!informado) {
                disjuntor.releasePermission(); // nunca deixar a licença do meio-aberto presa
            }
            TimeoutPorChamadaRequestFactory.limpar();
        }
    }

    private void registrarTimeout(RuntimeException e, Prazo prazo, String dependencia, String operacao,
                                  long proprioMs, long timeoutMs) {
        Throwable causa = e instanceof CancellationException ? e : causaDoTipo(e, HttpTimeoutException.class);
        if (causa == null) {
            return;
        }
        boolean conexao = causa instanceof HttpConnectTimeoutException;
        log.atWarn().setMessage("chamada.timeout")
                .addKeyValue("dep", dependencia)
                .addKeyValue("op", operacao)
                .addKeyValue("fase", conexao ? "conexao" : causa instanceof CancellationException ? "cancelada" : "leitura")
                .addKeyValue("timeoutMs", conexao ? parametros.conexaoMs() : timeoutMs)
                .addKeyValue("proprioMs", proprioMs)
                .addKeyValue("limitadoPeloPrazo", !conexao && timeoutMs < proprioMs)
                .addKeyValue("restanteMs", prazo.restanteMs())
                .log();
    }

    private String detalhe(RuntimeException e, TipoFalha tipo, long timeoutMs) {
        Throwable causa = e instanceof CancellationException ? e : causaDoTipo(e, HttpTimeoutException.class);
        if (causa instanceof HttpConnectTimeoutException) {
            return "sem conexão em " + parametros.conexaoMs() + " ms";
        }
        if (causa != null) {
            return "sem resposta em " + timeoutMs + " ms";
        }
        return switch (tipo) {
            case NAO_ENVIADA -> "conexão não estabelecida (" + raiz(e) + ")";
            case ENVIADA_SEM_RESPOSTA -> "conexão encerrada sem resposta (" + raiz(e) + ")";
            case RESPOSTA_COM_ERRO -> "resposta inválida (" + raiz(e) + ")";
        };
    }

    private static <X extends Throwable> X causaDoTipo(Throwable e, Class<X> tipo) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (tipo.isInstance(t)) {
                return tipo.cast(t);
            }
        }
        return null;
    }

    private static String raiz(Throwable e) {
        Throwable t = e;
        while (t.getCause() != null && t.getCause() != t) {
            t = t.getCause();
        }
        return t.getClass().getSimpleName() + (t.getMessage() == null ? "" : ": " + t.getMessage());
    }
}
