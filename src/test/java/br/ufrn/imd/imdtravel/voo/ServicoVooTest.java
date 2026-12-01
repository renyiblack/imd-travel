package br.ufrn.imd.imdtravel.voo;

import br.ufrn.imd.imdtravel.SemDisjuntor;
import br.ufrn.imd.imdtravel.RelogioDeTeste;
import br.ufrn.imd.imdtravel.ServidorDeTeste;
import br.ufrn.imd.imdtravel.ServidorDeTeste.Resposta;
import br.ufrn.imd.imdtravel.client.Chamadas;
import br.ufrn.imd.imdtravel.client.FalhaDependenciaException;
import br.ufrn.imd.imdtravel.client.Mensagens.Voo;
import br.ufrn.imd.imdtravel.compra.NaoEncontradoException;
import br.ufrn.imd.imdtravel.prazo.ParametrosPrazo;
import br.ufrn.imd.imdtravel.prazo.Prazo;
import br.ufrn.imd.imdtravel.voo.ServicoVoo.VooObtido;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** flight 300 ms para o teste ser rápido; preenchimento espera até 5 s. */
class ServicoVooTest {

    private static final ParametrosPrazo PRAZOS = new ParametrosPrazo(4500, 100, 100, 300, 500, 2500, 1500, 500);
    private static final ParametrosVoo VOO = new ParametrosVoo(3600, 5000);
    private static final String CORPO = "{\"flight\":\"IMD200\",\"day\":\"2026-12-05\",\"priceUSD\":469.50,\"seatsAvailable\":20}";

    @TempDir
    Path pasta;

    private ServidorDeTeste airlinesHub;
    private volatile IntFunction<Resposta> flight = n -> Resposta.ok(CORPO);
    private final RelogioDeTeste relogio = new RelogioDeTeste(Instant.parse("2026-12-01T10:00:00Z"));
    private final ExecutorService executor = Executors.newFixedThreadPool(2);
    private CacheVoos cache;
    private ServicoVoo servico;

    @BeforeEach
    void subir() throws Exception {
        airlinesHub = new ServidorDeTeste().rota("/flight", n -> flight.apply(n));
        cache = new CacheVoos(pasta.toString(), new ObjectMapper());
        servico = new ServicoVoo(airlinesHub.cliente("airlineshub", PRAZOS.conexaoMs()), new Chamadas(PRAZOS, SemDisjuntor.disjuntores()),
                PRAZOS, VOO, cache, relogio, executor);
    }

    @AfterEach
    void descer() {
        airlinesHub.close();
        executor.shutdownNow();
    }

    private VooObtido obter() {
        return servico.obter("IMD200", "2026-12-05", Prazo.desde(System.nanoTime(), PRAZOS.compraMs()));
    }

    private void esperarPreenchimentos() throws InterruptedException {
        executor.shutdown();
        assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
    }

    @Test
    void respostaNormalAtualizaOCache() {
        VooObtido v = obter();
        assertFalse(v.doCache());
        assertEquals(new BigDecimal("469.50"), cache.buscar("IMD200", "2026-12-05").orElseThrow().priceUSD());
    }

    @Test
    void timeoutComCacheValidoUsaOPrecoGuardado() {
        cache.guardar("IMD200", "2026-12-05", new Voo("IMD200", "2026-12-05", new BigDecimal("469.50"), 7), relogio.instant());
        relogio.avancar(Duration.ofSeconds(3600)); // no limite
        flight = n -> Resposta.pendurada(CORPO);

        VooObtido v = obter();
        assertTrue(v.doCache());
        assertEquals(new BigDecimal("469.50"), v.voo().priceUSD());
    }

    @Test
    void cacheExpiradoNaoEhUsado() {
        cache.guardar("IMD200", "2026-12-05", new Voo("IMD200", "2026-12-05", new BigDecimal("469.50"), 7), relogio.instant());
        relogio.avancar(Duration.ofSeconds(3601));
        flight = n -> Resposta.status(500);

        FalhaDependenciaException e = assertThrows(FalhaDependenciaException.class, this::obter);
        assertTrue(e.getMessage().contains("3601 s (máximo 3600 s)"), e.getMessage());
    }

    @Test
    void semCacheAFalhaSobe() {
        flight = n -> Resposta.status(503);
        FalhaDependenciaException e = assertThrows(FalhaDependenciaException.class, this::obter);
        assertTrue(e.getMessage().contains("sem preço em cache"), e.getMessage());
    }

    @Test
    void parInexistenteContinua404MesmoComCacheDeOutroPar() {
        cache.guardar("IMD200", "2026-12-05", new Voo("IMD200", "2026-12-05", new BigDecimal("469.50"), 7), relogio.instant());
        flight = n -> Resposta.status(404);
        assertThrows(NaoEncontradoException.class, this::obter);
    }

    @Test
    void respostaAtrasadaPreencheOCacheComUmPreenchimentoPorPar() throws Exception {
        flight = n -> Resposta.pendurada(CORPO); // como a falha Tempo: todas esperam o fim da janela

        assertThrows(FalhaDependenciaException.class, this::obter); // compra 1: timeout, sem cache
        assertThrows(FalhaDependenciaException.class, this::obter); // compra 2: idem; preenchimento já em voo

        assertTrue(cache.buscar("IMD200", "2026-12-05").isEmpty());
        long limite = System.currentTimeMillis() + 2000;
        while (airlinesHub.chamadas("/flight") < 3 && System.currentTimeMillis() < limite) {
            Thread.sleep(20);
        }
        Thread.sleep(200);
        assertEquals(3, airlinesHub.chamadas("/flight"), "2 compras + 1 preenchimento (não 2)");

        airlinesHub.soltar(); // fim da "janela"
        esperarPreenchimentos();

        assertEquals(new BigDecimal("469.50"), cache.buscar("IMD200", "2026-12-05").orElseThrow().priceUSD());
    }

    @Test
    void depoisDoPreenchimentoAProximaCompraUsaOCache() throws Exception {
        flight = n -> n == 2 ? Resposta.ok(CORPO) : Resposta.pendurada(CORPO); // a 2ª requisição é o preenchimento
        assertThrows(FalhaDependenciaException.class, this::obter);
        esperarPreenchimentos();

        // Próxima compra, ainda na "janela": timeout de novo, mas agora há preço em cache.
        flight = n -> Resposta.pendurada(CORPO);
        ServicoVoo outro = new ServicoVoo(airlinesHub.cliente("airlineshub", PRAZOS.conexaoMs()), new Chamadas(PRAZOS, SemDisjuntor.disjuntores()),
                PRAZOS, VOO, cache, relogio, tarefa -> { }); // descarta o novo preenchimento
        assertTrue(outro.obter("IMD200", "2026-12-05", Prazo.desde(System.nanoTime(), PRAZOS.compraMs())).doCache());
    }
}
