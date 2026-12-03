package br.ufrn.imd.imdtravel.bonus;

import br.ufrn.imd.imdtravel.RelogioDeTeste;
import br.ufrn.imd.imdtravel.ServidorDeTeste;
import br.ufrn.imd.imdtravel.ServidorDeTeste.Resposta;
import br.ufrn.imd.imdtravel.client.Chamadas;
import br.ufrn.imd.imdtravel.client.Disjuntores;
import br.ufrn.imd.imdtravel.client.ParametrosDisjuntor;
import br.ufrn.imd.imdtravel.client.TipoFalha;
import br.ufrn.imd.imdtravel.prazo.ParametrosPrazo;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** O worker do bônus com o disjuntor do fidelity de verdade: aberto → não consulta nem envia. */
class EntregadorBonusDisjuntorTest {

    private static final ParametrosPrazo PRAZOS = new ParametrosPrazo(4500, 100, 300, 800, 500, 2500, 1500, 500);

    @TempDir
    Path pasta;

    private ServidorDeTeste fidelity;
    private final Disjuntores disjuntores = new Disjuntores(new ParametrosDisjuntor(true, 4, 3, 50, 10_000, 300, 1));
    private final ScheduledThreadPoolExecutor parado = new ScheduledThreadPoolExecutor(1) {
        @Override
        public ScheduledFuture<?> schedule(Runnable comando, long atraso, TimeUnit unidade) {
            return null;
        }
    };
    private OutboxBonus outbox;
    private EntregadorBonus entregador;

    @BeforeEach
    void subir() throws Exception {
        fidelity = new ServidorDeTeste()
                .rota("/points", n -> Resposta.ok("{\"user\":\"ana\",\"totalPoints\":0,\"entries\":[]}"))
                .rota("/bonus", n -> new Resposta(201, "{}", false));
        outbox = new OutboxBonus(pasta.toString(), new ObjectMapper());
        RelogioDeTeste relogio = new RelogioDeTeste(Instant.parse("2026-12-01T10:00:00Z"));
        entregador = new EntregadorBonus(fidelity.cliente("fidelity", 300), new Chamadas(PRAZOS, disjuntores),
                PRAZOS, new ParametrosBonus(150, 300, 400, 1000), outbox, relogio, parado);
        outbox.adicionar(Pendencia.nova("cid-1", "ana", 469, "tx-1", TipoFalha.NAO_ENVIADA, relogio.instant()));
    }

    @AfterEach
    void descer() {
        fidelity.close();
        parado.shutdownNow();
    }

    @Test
    void abertoNaoConsultaNemEnviaEVoltaNaHoraDoTeste() throws Exception {
        disjuntores.para("fidelity", "GET /points").transitionToOpenState();

        long espera = entregador.rodada();
        assertTrue(espera > 150 && espera <= 300, "espera até a chamada de teste: " + espera);
        assertEquals(0, fidelity.chamadas("/points"));
        assertEquals(0, fidelity.chamadas("/bonus"));
        assertEquals(1, outbox.tamanho());

        Thread.sleep(320); // passou o tempo em aberto: a consulta é a chamada de teste
        entregador.rodada();
        assertEquals(1, fidelity.chamadas("/points"));
        assertEquals(1, fidelity.chamadas("/bonus"));
        assertEquals(0, outbox.tamanho());
        assertEquals("fechado", disjuntores.estados().get(Disjuntores.FIDELITY));
    }
}
