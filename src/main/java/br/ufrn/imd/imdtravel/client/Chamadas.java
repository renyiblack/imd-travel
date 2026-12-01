package br.ufrn.imd.imdtravel.client;

import br.ufrn.imd.imdtravel.prazo.ChamadaNaoIniciadaException;
import br.ufrn.imd.imdtravel.prazo.ParametrosPrazo;
import br.ufrn.imd.imdtravel.prazo.Prazo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.concurrent.CancellationException;
import java.util.function.Supplier;

/**
 * Executa uma chamada a uma dependência dentro do prazo da compra.
 *
 * Antes: calcula o timeout pelo prazo restante e não inicia a chamada se ele não comportar o
 * mínimo exigido. Depois: converte qualquer falha de E/S ou de resposta em
 * {@link FalhaDependenciaException}, já classificada. As exceções lançadas pelos tratadores de
 * status (404, 409) passam sem mudança, como na Parte 1.
 */
@Component
public class Chamadas {

    private static final Logger log = LoggerFactory.getLogger(Chamadas.class);

    private final ParametrosPrazo parametros;

    public Chamadas(ParametrosPrazo parametros) {
        this.parametros = parametros;
    }

    public <T> T executar(Prazo prazo, String dependencia, String operacao,
                          long proprioMs, long minimoMs, Supplier<T> chamada) {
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

        TimeoutPorChamadaRequestFactory.definir(Duration.ofMillis(timeoutMs));
        try {
            return chamada.get();
        } catch (RestClientException | CancellationException e) {
            // CancellationException: o TimeoutHandler do Spring cancelou a requisição no timeout
            // e ela sai sem ser embrulhada em ResourceAccessException.
            TipoFalha tipo = TipoFalha.classificar(e);
            String detalhe = detalhe(e, tipo, timeoutMs);
            registrarTimeout(e, prazo, dependencia, operacao, proprioMs, timeoutMs);
            throw new FalhaDependenciaException(dependencia, operacao, tipo, detalhe, e);
        } finally {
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
