package br.ufrn.imd.imdtravel.bonus;

import br.ufrn.imd.imdtravel.client.Chamadas;
import br.ufrn.imd.imdtravel.client.DisjuntorAbertoException;
import br.ufrn.imd.imdtravel.client.FalhaDependenciaException;
import br.ufrn.imd.imdtravel.client.Mensagens.PedidoBonus;
import br.ufrn.imd.imdtravel.client.Mensagens.Pontos;
import br.ufrn.imd.imdtravel.client.TipoFalha;
import br.ufrn.imd.imdtravel.log.Correlacao;
import br.ufrn.imd.imdtravel.prazo.ParametrosPrazo;
import br.ufrn.imd.imdtravel.prazo.Prazo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Entrega assíncrona dos bônus do outbox, exatamente uma vez (P5).
 *
 * Um único worker (uma thread, uma rodada por vez) fica ativo enquanto houver pendências. Em cada
 * rodada, para cada pendência:
 *   1. GET /points?user= (uma vez por usuário); se falhar, nada muda e a rodada para;
 *   2. cid em entries → entregue, sem POST ("reconciliado");
 *   3. cid ausente: reenvia na hora se o último POST certamente não saiu (NAO_ENVIADA); se ele pode
 *      ter saído, só reenvia depois de duas consultas respondidas, distantes ao menos
 *      BONUS_SETTLE_MS, sem o cid: um POST antigo ainda no socket já teria sido processado;
 *   4. o reenvio leva o cid ORIGINAL no X-Correlation-Id (é dali que o Fidelity o grava);
 *   5. 201 → entregue ("reenviado"); qualquer falha → guarda o tipo e espera.
 * Espera entre rodadas: BONUS_RETRY_MS; depois de falha, dobra até BONUS_RETRY_MAX_MS.
 * Com o disjuntor do fidelity aberto, a rodada não consulta nem envia: volta quando ele admitir a
 * chamada de teste (P7: deixa de sobrecarregar o Fidelity).
 */
@Component
public class EntregadorBonus {

    private static final Logger log = LoggerFactory.getLogger(EntregadorBonus.class);
    private static final String DEP = "fidelity";

    enum Acao { ENTREGUE, REENVIAR, AGUARDAR }

    /** A decisão de uma rodada para uma pendência, dado o que o /points mostrou. */
    static Acao decidir(Pendencia p, boolean cidPresente, Instant agora, long assentamentoMs) {
        if (cidPresente) {
            return Acao.ENTREGUE;
        }
        if (p.ultimoTipoFalha() == TipoFalha.NAO_ENVIADA) {
            return Acao.REENVIAR;
        }
        Instant primeira = p.primeiraConsultaSemCid();
        if (primeira != null && Duration.between(primeira, agora).toMillis() >= assentamentoMs) {
            return Acao.REENVIAR;
        }
        return Acao.AGUARDAR;
    }

    /** Espera crescente: intervalo-base, dobrando a cada falha seguida, até o teto. */
    static final class Espera {
        private final long base;
        private final long teto;
        private long atual;

        Espera(long base, long teto) {
            this.base = base;
            this.teto = teto;
        }

        long depoisDeFalha() {
            atual = atual == 0 ? base : Math.min(atual * 2, teto);
            return atual;
        }

        long depoisDeSucesso() {
            atual = 0;
            return base;
        }
    }

    private final RestClient fidelity;
    private final Chamadas chamadas;
    private final ParametrosPrazo prazos;
    private final ParametrosBonus parametros;
    private final OutboxBonus outbox;
    private final Clock relogio;
    private final ScheduledExecutorService executor;
    private final Espera espera;
    private final AtomicBoolean agendado = new AtomicBoolean();

    @Autowired
    public EntregadorBonus(@Qualifier("fidelity") RestClient fidelity, Chamadas chamadas, ParametrosPrazo prazos,
                           ParametrosBonus parametros, OutboxBonus outbox, Clock relogio) {
        this(fidelity, chamadas, prazos, parametros, outbox, relogio,
                Executors.newSingleThreadScheduledExecutor(r -> {
                    Thread t = new Thread(r, "imdtravel-bonus");
                    t.setDaemon(true);
                    return t;
                }));
    }

    /** Com o executor do worker injetado (testes). */
    public EntregadorBonus(RestClient fidelity, Chamadas chamadas, ParametrosPrazo prazos, ParametrosBonus parametros,
                    OutboxBonus outbox, Clock relogio, ScheduledExecutorService executor) {
        this.fidelity = fidelity;
        this.chamadas = chamadas;
        this.prazos = prazos;
        this.parametros = parametros;
        this.outbox = outbox;
        this.relogio = relogio;
        this.executor = executor;
        this.espera = new Espera(parametros.intervaloMs(), parametros.intervaloMaxMs());
    }

    /** Na subida: pendências recarregadas do volume voltam a ser entregues pela mesma regra. */
    @EventListener(ApplicationReadyEvent.class)
    public void aoSubir() {
        int n = outbox.tamanho();
        if (n > 0) {
            log.atInfo().setMessage("bonus.pendencias_recarregadas").addKeyValue("pendencias", n).log();
            acordar();
        }
    }

    /** Um bônus de venda confirmada cujo POST em linha falhou (ou nem começou) entra no outbox. */
    public void registrar(String cid, String user, long bonus, String transactionId, TipoFalha tipo) {
        String id = cid != null ? cid : "bonus-" + transactionId;
        outbox.adicionar(Pendencia.nova(id, user, bonus, transactionId, tipo, relogio.instant()));
        log.atInfo().setMessage("bonus.pendente_registrado")
                .addKeyValue("user", user)
                .addKeyValue("bonus", bonus)
                .addKeyValue("tipo", tipo.name())
                .addKeyValue("pendencias", outbox.tamanho())
                .log();
        acordar();
    }

    /** Agenda uma rodada já, se o worker não estiver agendado. Nunca há duas rodadas ao mesmo tempo. */
    public void acordar() {
        if (agendado.compareAndSet(false, true)) {
            executor.schedule(this::executarRodada, 0, TimeUnit.MILLISECONDS);
        }
    }

    private void executarRodada() {
        long atraso;
        try {
            atraso = rodada();
        } catch (RuntimeException e) {
            log.atError().setMessage("bonus.rodada_falhou").addKeyValue("erro", e.toString()).log();
            atraso = espera.depoisDeFalha();
        }
        if (outbox.tamanho() > 0) {
            outbox.marcarProximaTentativa(relogio.instant().plusMillis(atraso));
            executor.schedule(this::executarRodada, atraso, TimeUnit.MILLISECONDS);
            return;
        }
        agendado.set(false);
        // Uma pendência pode ter entrado entre a última leitura e o set(false).
        if (outbox.tamanho() > 0) {
            acordar();
        }
    }

    /** Uma rodada sobre todas as pendências; devolve a espera até a próxima (ms). */
    long rodada() {
        // Disjuntor do fidelity aberto: nem consulta nem envia; volta quando ele admitir o teste.
        long quarentena = chamadas.esperaAteTeste(DEP, "GET /points");
        if (quarentena > 0) {
            return quarentena;
        }
        Map<String, Set<String>> cidsPorUsuario = new HashMap<>();
        Instant proximoAssentamento = null;
        for (Pendencia p : outbox.listar()) {
            MDC.put(Correlacao.MDC_CID, p.cid());
            try {
                Set<String> cids = cidsPorUsuario.get(p.user());
                if (cids == null) {
                    try {
                        cids = consultar(p.user());
                    } catch (DisjuntorAbertoException e) {
                        // Recusada pelo disjuntor (outro caminho fez a chamada de teste): o Fidelity
                        // não respondeu nem deixou de responder; o assentamento fica como está.
                        return Math.max(parametros.intervaloMs(), chamadas.esperaAteTeste(DEP, "GET /points"));
                    } catch (FalhaDependenciaException e) {
                        log.atWarn().setMessage("bonus.consulta_falhou").addKeyValue("erro", e.getMessage()).log();
                        // "O Fidelity respondeu as duas": uma consulta falha zera o assentamento.
                        outbox.listar().stream().filter(x -> x.primeiraConsultaSemCidEm() != null)
                                .forEach(x -> outbox.atualizar(x.comPrimeiraConsultaSemCid(null)));
                        return espera.depoisDeFalha();
                    }
                    cidsPorUsuario.put(p.user(), cids);
                }
                Instant agora = relogio.instant();
                switch (decidir(p, cids.contains(p.cid()), agora, parametros.assentamentoMs())) {
                    case ENTREGUE -> entregue(p, "reconciliado");
                    case AGUARDAR -> {
                        Pendencia atual = p;
                        if (p.primeiraConsultaSemCid() == null) {
                            atual = p.comPrimeiraConsultaSemCid(agora);
                            outbox.atualizar(atual);
                        }
                        Instant prazo = atual.primeiraConsultaSemCid().plusMillis(parametros.assentamentoMs());
                        if (proximoAssentamento == null || prazo.isBefore(proximoAssentamento)) {
                            proximoAssentamento = prazo;
                        }
                        log.atInfo().setMessage("bonus.aguardando_assentamento")
                                .addKeyValue("ultimoTipoFalha", p.ultimoTipoFalha().name())
                                .addKeyValue("ate", prazo.toString())
                                .log();
                    }
                    case REENVIAR -> {
                        Pendencia emVoo = p.emVoo();
                        outbox.atualizar(emVoo); // se o processo cair durante o POST, exigirá assentamento
                        try {
                            reenviar(p);
                            entregue(emVoo, "reenviado");
                            cids.add(p.cid());
                        } catch (DisjuntorAbertoException e) {
                            outbox.atualizar(p); // não saiu: a pendência volta a ser o que era
                            return Math.max(parametros.intervaloMs(), chamadas.esperaAteTeste(DEP, "POST /bonus"));
                        } catch (FalhaDependenciaException e) {
                            outbox.atualizar(emVoo.falhou(e.tipo()));
                            log.atWarn().setMessage("bonus.reenvio_falhou")
                                    .addKeyValue("tentativas", emVoo.tentativas())
                                    .addKeyValue("tipo", e.tipo().name())
                                    .addKeyValue("erro", e.getMessage())
                                    .log();
                            return espera.depoisDeFalha();
                        }
                    }
                }
            } finally {
                MDC.remove(Correlacao.MDC_CID);
            }
        }
        long base = espera.depoisDeSucesso();
        if (proximoAssentamento != null) {
            return Math.max(0, Duration.between(relogio.instant(), proximoAssentamento).toMillis());
        }
        return base;
    }

    private Set<String> consultar(String user) {
        Pontos pontos = chamadas.executar(prazoDoWorker(), DEP, "GET /points", parametros.timeoutMs(),
                prazos.conexaoMs(), () -> fidelity.get()
                        .uri(u -> u.path("/points").queryParam("user", user).build())
                        .retrieve()
                        .body(Pontos.class));
        Set<String> cids = new HashSet<>();
        if (pontos != null && pontos.entries() != null) {
            pontos.entries().forEach(e -> cids.add(e.cid()));
        }
        return cids;
    }

    /** O cid original está no MDC: o interceptor o põe no X-Correlation-Id, de onde o Fidelity o grava. */
    private void reenviar(Pendencia p) {
        chamadas.executar(prazoDoWorker(), DEP, "POST /bonus (reenvio)", parametros.timeoutMs(),
                prazos.conexaoMs(), () -> fidelity.post()
                        .uri("/bonus")
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(new PedidoBonus(p.user(), p.bonus()))
                        .retrieve()
                        .toBodilessEntity());
    }

    private Prazo prazoDoWorker() {
        return Prazo.desde(System.nanoTime(), parametros.timeoutMs() + prazos.margemMs());
    }

    private void entregue(Pendencia p, String origem) {
        outbox.remover(p.cid());
        log.atInfo().setMessage("bonus.entregue")
                .addKeyValue("ms", Duration.between(p.criado(), relogio.instant()).toMillis())
                .addKeyValue("origem", origem)
                .addKeyValue("user", p.user())
                .addKeyValue("bonus", p.bonus())
                .addKeyValue("tentativas", p.tentativas())
                .addKeyValue("pendencias", outbox.tamanho())
                .log();
    }
}
