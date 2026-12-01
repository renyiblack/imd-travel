package br.ufrn.imd.imdtravel.bonus;

import br.ufrn.imd.imdtravel.SemDisjuntor;
import br.ufrn.imd.imdtravel.RelogioDeTeste;
import br.ufrn.imd.imdtravel.ServidorDeTeste;
import br.ufrn.imd.imdtravel.ServidorDeTeste.Resposta;
import br.ufrn.imd.imdtravel.bonus.EntregadorBonus.Acao;
import br.ufrn.imd.imdtravel.bonus.EntregadorBonus.Espera;
import br.ufrn.imd.imdtravel.client.Chamadas;
import br.ufrn.imd.imdtravel.client.TipoFalha;
import br.ufrn.imd.imdtravel.prazo.ParametrosPrazo;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EntregadorBonusTest {

    private static final ParametrosPrazo PRAZOS = new ParametrosPrazo(4500, 100, 300, 800, 500, 2500, 1500, 500);
    private static final ParametrosBonus BONUS = new ParametrosBonus(150, 300, 400, 1000);
    private static final String SEM_ENTRADAS = "{\"user\":\"ana\",\"totalPoints\":0,\"entries\":[]}";
    private static final String COM_CID_1 =
            "{\"user\":\"ana\",\"totalPoints\":469,\"entries\":[{\"bonus\":469,\"cid\":\"cid-1\",\"ts\":\"x\"}]}";

    @TempDir
    Path pasta;

    private final RelogioDeTeste relogio = new RelogioDeTeste(Instant.parse("2026-12-01T10:00:00Z"));
    private volatile IntFunction<Resposta> points = n -> Resposta.ok(SEM_ENTRADAS);
    private volatile IntFunction<Resposta> bonus = n -> new Resposta(201, "{}", false);
    private ServidorDeTeste fidelity;
    private OutboxBonus outbox;
    /** Executor que só conta os agendamentos: as rodadas são chamadas à mão no teste. */
    private final AtomicInteger agendamentos = new AtomicInteger();
    private final ScheduledThreadPoolExecutor contador = new ScheduledThreadPoolExecutor(1) {
        @Override
        public ScheduledFuture<?> schedule(Runnable comando, long atraso, TimeUnit unidade) {
            agendamentos.incrementAndGet();
            return null;
        }
    };
    private EntregadorBonus entregador;

    @BeforeEach
    void subir() throws Exception {
        fidelity = new ServidorDeTeste()
                .rota("/points", n -> points.apply(n))
                .rota("/bonus", n -> bonus.apply(n));
        outbox = new OutboxBonus(pasta.toString(), new ObjectMapper());
        entregador = new EntregadorBonus(fidelity.cliente("fidelity", PRAZOS.conexaoMs()), new Chamadas(PRAZOS, SemDisjuntor.disjuntores()),
                PRAZOS, BONUS, outbox, relogio, contador);
    }

    @AfterEach
    void descer() {
        fidelity.close();
        contador.shutdownNow();
    }

    private Pendencia pendente(TipoFalha tipo) {
        Pendencia p = Pendencia.nova("cid-1", "ana", 469, "tx-1", tipo, relogio.instant());
        outbox.adicionar(p);
        return p;
    }

    // --- decisão (função pura) ---------------------------------------------------------------

    @Test
    void decisaoParaCadaCombinacao() {
        Instant t = relogio.instant();
        Pendencia naoEnviada = Pendencia.nova("c", "u", 1, "tx", TipoFalha.NAO_ENVIADA, t);
        Pendencia emDuvida = Pendencia.nova("c", "u", 1, "tx", TipoFalha.ENVIADA_SEM_RESPOSTA, t);
        Pendencia comErro = Pendencia.nova("c", "u", 1, "tx", TipoFalha.RESPOSTA_COM_ERRO, t);

        assertEquals(Acao.ENTREGUE, EntregadorBonus.decidir(naoEnviada, true, t, 400));
        assertEquals(Acao.ENTREGUE, EntregadorBonus.decidir(emDuvida, true, t, 400));
        assertEquals(Acao.REENVIAR, EntregadorBonus.decidir(naoEnviada, false, t, 400));
        assertEquals(Acao.AGUARDAR, EntregadorBonus.decidir(emDuvida, false, t, 400), "sem consulta anterior");
        assertEquals(Acao.AGUARDAR, EntregadorBonus.decidir(comErro, false, t, 400));

        Pendencia consultada = emDuvida.comPrimeiraConsultaSemCid(t);
        assertEquals(Acao.AGUARDAR, EntregadorBonus.decidir(consultada, false, t.plusMillis(399), 400));
        assertEquals(Acao.REENVIAR, EntregadorBonus.decidir(consultada, false, t.plusMillis(400), 400));
        assertEquals(Acao.ENTREGUE, EntregadorBonus.decidir(consultada, true, t.plusMillis(400), 400));
    }

    @Test
    void esperaCresceAteOTetoEVoltaAoBaseDepoisDeSucesso() {
        Espera e = new Espera(150, 300);
        assertEquals(150, e.depoisDeFalha());
        assertEquals(300, e.depoisDeFalha());
        assertEquals(300, e.depoisDeFalha());
        assertEquals(150, e.depoisDeSucesso());
        assertEquals(150, e.depoisDeFalha());
    }

    // --- rodadas contra um Fidelity local -----------------------------------------------------

    @Test
    void cidJaNoFidelityEhReconciliadoSemPost() {
        pendente(TipoFalha.ENVIADA_SEM_RESPOSTA);
        points = n -> Resposta.ok(COM_CID_1);
        entregador.rodada();
        assertEquals(0, outbox.tamanho());
        assertEquals(0, fidelity.chamadas("/bonus"));
    }

    @Test
    void naoEnviadaEhReenviadaNaHoraComOCidOriginal() {
        pendente(TipoFalha.NAO_ENVIADA);
        entregador.rodada();
        assertEquals(0, outbox.tamanho());
        assertEquals(List.of("cid-1"), fidelity.cids("/bonus"), "o POST leva o cid original no X-Correlation-Id");
        assertEquals(List.of("cid-1"), fidelity.cids("/points"));
    }

    @Test
    void emDuvidaSoReenviaDepoisDoAssentamento() {
        pendente(TipoFalha.ENVIADA_SEM_RESPOSTA);

        long espera = entregador.rodada(); // 1ª consulta sem o cid
        assertEquals(400, espera, "a próxima rodada é no fim do assentamento");
        assertEquals(0, fidelity.chamadas("/bonus"));
        assertNotNull(outbox.listar().get(0).primeiraConsultaSemCid());

        relogio.avancar(Duration.ofMillis(399));
        entregador.rodada();
        assertEquals(0, fidelity.chamadas("/bonus"), "ainda dentro do assentamento");

        relogio.avancar(Duration.ofMillis(1));
        entregador.rodada();
        assertEquals(1, fidelity.chamadas("/bonus"));
        assertEquals(0, outbox.tamanho());
    }

    @Test
    void postAntigoProcessadoDuranteOAssentamentoNaoDuplica() {
        // Caso da pausa: 1ª consulta ainda não vê o POST antigo; ele é processado; a 2ª vê.
        pendente(TipoFalha.ENVIADA_SEM_RESPOSTA);
        points = n -> n == 1 ? Resposta.ok(SEM_ENTRADAS) : Resposta.ok(COM_CID_1);

        entregador.rodada();
        relogio.avancar(Duration.ofMillis(400));
        entregador.rodada();

        assertEquals(0, outbox.tamanho());
        assertEquals(0, fidelity.chamadas("/bonus"), "reconciliado, sem reenvio");
    }

    @Test
    void consultaQueFalhaNaoMudaNadaEZeraOAssentamento() {
        pendente(TipoFalha.ENVIADA_SEM_RESPOSTA);
        entregador.rodada();
        assertNotNull(outbox.listar().get(0).primeiraConsultaSemCid());

        points = n -> Resposta.status(503);
        relogio.avancar(Duration.ofMillis(500));
        assertEquals(150, entregador.rodada());
        assertEquals(300, entregador.rodada());
        assertEquals(300, entregador.rodada(), "teto");

        assertEquals(1, outbox.tamanho());
        assertNull(outbox.listar().get(0).primeiraConsultaSemCid(), "o Fidelity precisa responder as duas consultas");
        assertEquals(0, fidelity.chamadas("/bonus"));
    }

    @Test
    void reenvioQueFalhaGuardaOTipoEContaATentativa() {
        pendente(TipoFalha.NAO_ENVIADA);
        bonus = n -> Resposta.status(500);
        entregador.rodada();

        Pendencia p = outbox.listar().get(0);
        assertEquals(TipoFalha.RESPOSTA_COM_ERRO, p.ultimoTipoFalha());
        assertEquals(2, p.tentativas());
        assertNull(p.primeiraConsultaSemCid());
    }

    @Test
    void umaConsultaPorUsuarioPorRodada() {
        outbox.adicionar(Pendencia.nova("cid-a", "ana", 1, "tx-a", TipoFalha.NAO_ENVIADA, relogio.instant()));
        outbox.adicionar(Pendencia.nova("cid-b", "ana", 2, "tx-b", TipoFalha.NAO_ENVIADA, relogio.instant()));
        entregador.rodada();
        assertEquals(1, fidelity.chamadas("/points"));
        assertEquals(List.of("cid-a", "cid-b"), fidelity.cids("/bonus"));
    }

    @Test
    void umUnicoWorkerMesmoComMuitosAvisosSimultaneos() throws Exception {
        ExecutorService threads = Executors.newFixedThreadPool(8);
        CountDownLatch largada = new CountDownLatch(1);
        for (int i = 0; i < 50; i++) {
            threads.execute(() -> {
                try {
                    largada.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                entregador.acordar();
            });
        }
        largada.countDown();
        threads.shutdown();
        assertTrue(threads.awaitTermination(5, TimeUnit.SECONDS));
        assertEquals(1, agendamentos.get());
    }

    @Test
    void registrarGravaNoOutboxEAcordaOWorker() {
        entregador.registrar("cid-9", "ana", 469, "tx-9", TipoFalha.ENVIADA_SEM_RESPOSTA);
        assertEquals(1, outbox.tamanho());
        assertEquals(TipoFalha.ENVIADA_SEM_RESPOSTA, outbox.listar().get(0).ultimoTipoFalha());
        assertEquals(1, agendamentos.get());
    }
}
