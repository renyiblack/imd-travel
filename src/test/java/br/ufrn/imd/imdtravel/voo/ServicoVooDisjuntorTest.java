package br.ufrn.imd.imdtravel.voo;

import br.ufrn.imd.imdtravel.RelogioDeTeste;
import br.ufrn.imd.imdtravel.ServidorDeTeste;
import br.ufrn.imd.imdtravel.ServidorDeTeste.Resposta;
import br.ufrn.imd.imdtravel.client.Chamadas;
import br.ufrn.imd.imdtravel.client.Disjuntores;
import br.ufrn.imd.imdtravel.client.FalhaDependenciaException;
import br.ufrn.imd.imdtravel.client.Mensagens.Voo;
import br.ufrn.imd.imdtravel.client.ParametrosDisjuntor;
import br.ufrn.imd.imdtravel.prazo.ParametrosPrazo;
import br.ufrn.imd.imdtravel.prazo.Prazo;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** O preço com o disjuntor do /flight de verdade: aberto → cache sem chamar e sem preenchimento. */
class ServicoVooDisjuntorTest {

    private static final ParametrosPrazo PRAZOS = new ParametrosPrazo(4500, 100, 100, 300, 500, 2500, 1500, 500);
    private static final String CORPO = "{\"flight\":\"IMD200\",\"day\":\"2026-12-05\",\"priceUSD\":469.50,\"seatsAvailable\":20}";

    @TempDir
    Path pasta;

    private ServidorDeTeste airlinesHub;
    private final Disjuntores disjuntores = new Disjuntores(new ParametrosDisjuntor(true, 4, 3, 50, 10_000, 30_000, 1));
    private final AtomicInteger preenchimentos = new AtomicInteger();

    @AfterEach
    void descer() {
        airlinesHub.close();
    }

    private ServicoVoo servico(CacheVoos cache) throws Exception {
        airlinesHub = new ServidorDeTeste().rota("/flight", n -> Resposta.pendurada(CORPO)); // falha Tempo
        return new ServicoVoo(airlinesHub.cliente("airlineshub", PRAZOS.conexaoMs()), new Chamadas(PRAZOS, disjuntores),
                PRAZOS, new ParametrosVoo(3600, 5000), cache,
                new RelogioDeTeste(Instant.parse("2026-12-01T10:00:00Z")), tarefa -> preenchimentos.incrementAndGet());
    }

    private static Prazo prazo() {
        return Prazo.desde(System.nanoTime(), PRAZOS.compraMs());
    }

    @Test
    void abertoUsaOCacheNaHoraSemChamarESemPreencher() throws Exception {
        CacheVoos cache = new CacheVoos(pasta.toString(), new ObjectMapper());
        cache.guardar("IMD200", "2026-12-05", new Voo("IMD200", "2026-12-05", new BigDecimal("469.50"), 20),
                Instant.parse("2026-12-01T10:00:00Z"));
        ServicoVoo servico = servico(cache);
        for (int i = 0; i < 3; i++) {
            assertTrue(servico.obter("IMD200", "2026-12-05", prazo()).doCache()); // timeout de 300 ms cada
        }
        assertEquals("aberto", disjuntores.estados().get(Disjuntores.FLIGHT));
        assertEquals(3, airlinesHub.chamadas("/flight"));
        int preenchimentosAntes = preenchimentos.get();

        long t0 = System.nanoTime();
        assertTrue(servico.obter("IMD200", "2026-12-05", prazo()).doCache());
        assertTrue((System.nanoTime() - t0) / 1_000_000 < 100, "sem esperar o timeout");
        servico.preencherEmSegundoPlano("IMD200", "2026-12-05");
        assertEquals(3, airlinesHub.chamadas("/flight"), "aberto: nenhuma chamada nova");
        assertEquals(preenchimentosAntes, preenchimentos.get(), "aberto: nenhum preenchimento");
    }

    @Test
    void abertoSemCacheFalhaRapido() throws Exception {
        ServicoVoo servico = servico(new CacheVoos(pasta.toString(), new ObjectMapper()));
        disjuntores.para("airlineshub", "GET /flight").transitionToOpenState();
        long t0 = System.nanoTime();
        FalhaDependenciaException e = assertThrows(FalhaDependenciaException.class,
                () -> servico.obter("IMD200", "2026-12-05", prazo()));
        assertTrue((System.nanoTime() - t0) / 1_000_000 < 100);
        assertTrue(e.getMessage().contains("quarentena"), e.getMessage());
        assertEquals(0, airlinesHub.chamadas("/flight"));
    }
}
