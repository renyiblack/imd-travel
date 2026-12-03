package br.ufrn.imd.imdtravel.client;

import br.ufrn.imd.imdtravel.compra.EsgotadoException;
import br.ufrn.imd.imdtravel.compra.NaoEncontradoException;
import br.ufrn.imd.imdtravel.prazo.ParametrosPrazo;
import br.ufrn.imd.imdtravel.prazo.Prazo;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.net.ConnectException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** O disjuntor no ponto único Chamadas: o que conta como falha, quando abre, o meio-aberto. */
class DisjuntoresTest {

    private static final ParametrosPrazo PRAZOS = new ParametrosPrazo(4500, 100, 300, 800, 500, 2500, 1500, 500);
    /** janela 4, mínimo 3, limiar 50%, 200 ms em aberto (300 ms no fidelity), 1 chamada de teste */
    private final Disjuntores disjuntores = new Disjuntores(new ParametrosDisjuntor(true, 4, 3, 50, 200, 300, 1));
    private final Chamadas chamadas = new Chamadas(PRAZOS, disjuntores);
    private final AtomicInteger executadas = new AtomicInteger();

    private Prazo prazo() {
        return Prazo.desde(System.nanoTime(), PRAZOS.compraMs());
    }

    private <T> Supplier<T> conta(Supplier<T> s) {
        return () -> {
            executadas.incrementAndGet();
            return s.get();
        };
    }

    private static Supplier<String> timeout() {
        return () -> {
            throw new ResourceAccessException("I/O", new HttpTimeoutException("Request timed out"));
        };
    }

    private void falhar(String dep, String op, int vezes) {
        for (int i = 0; i < vezes; i++) {
            assertThrows(FalhaDependenciaException.class,
                    () -> chamadas.executar(prazo(), dep, op, 800, 300, conta(timeout())));
        }
    }

    private String estado(String nome) {
        return disjuntores.estados().get(nome);
    }

    @Test
    void abreDepoisDoMinimoDeFalhasNoLimiarERecusaSemExecutar() {
        falhar("airlineshub", "GET /flight", 2);
        assertEquals("fechado", estado(Disjuntores.FLIGHT), "2 chamadas: abaixo do mínimo");
        falhar("airlineshub", "GET /flight", 1);
        assertEquals("aberto", estado(Disjuntores.FLIGHT));

        int antes = executadas.get();
        FalhaDependenciaException e = assertThrows(FalhaDependenciaException.class,
                () -> chamadas.executar(prazo(), "airlineshub", "GET /flight", 800, 300, conta(() -> "nunca")));
        assertInstanceOf(DisjuntorAbertoException.class, e);
        assertEquals(TipoFalha.NAO_ENVIADA, e.tipo());
        assertEquals(antes, executadas.get(), "aberto: a chamada não é executada");
        assertTrue(chamadas.esperaAteTeste("airlineshub", "GET /flight") > 0);
        assertEquals("aberto", disjuntores.estados().get(Disjuntores.FLIGHT));
    }

    @Test
    void naoEnviadaERespostaComErroTambemContam() {
        for (int i = 0; i < 2; i++) {
            assertThrows(FalhaDependenciaException.class, () -> chamadas.executar(prazo(), "fidelity", "POST /bonus", 500, 300,
                    () -> { throw new ResourceAccessException("I/O", new ConnectException()); }));
        }
        assertThrows(FalhaDependenciaException.class, () -> chamadas.executar(prazo(), "fidelity", "GET /points", 500, 300,
                () -> { throw HttpServerErrorException.create(HttpStatus.INTERNAL_SERVER_ERROR, "x", null, null, null); }));
        assertEquals("aberto", disjuntores.estados().get(Disjuntores.FIDELITY), "/bonus e /points: o mesmo disjuntor");
    }

    @Test
    void respostas404E409NaoContam() {
        for (int i = 0; i < 5; i++) {
            assertThrows(NaoEncontradoException.class, () -> chamadas.executar(prazo(), "airlineshub", "GET /flight", 800, 300,
                    () -> { throw new NaoEncontradoException(); }));
            assertThrows(EsgotadoException.class, () -> chamadas.executar(prazo(), "airlineshub", "POST /sell", 2500, 1500,
                    () -> { throw new EsgotadoException(); }));
        }
        assertEquals("fechado", disjuntores.estados().get(Disjuntores.FLIGHT));
        assertEquals("fechado", disjuntores.estados().get(Disjuntores.SELL));
    }

    @Test
    void taxaRejeitadaContaComoFalha() {
        for (int i = 0; i < 3; i++) {
            chamadas.executar(prazo(), "exchange", "GET /convert", 500, 300, () -> "taxa 0", r -> true);
        }
        assertEquals("aberto", disjuntores.estados().get(Disjuntores.EXCHANGE));
    }

    @Test
    void naoIniciadaPorFaltaDePrazoNaoConta() {
        Prazo esgotado = Prazo.desde(System.nanoTime() - Duration.ofSeconds(5).toNanos(), PRAZOS.compraMs());
        for (int i = 0; i < 5; i++) {
            assertThrows(FalhaDependenciaException.class,
                    () -> chamadas.executar(esgotado, "airlineshub", "POST /sell", 2500, 1500, conta(() -> "x")));
        }
        assertEquals(0, executadas.get());
        assertEquals("fechado", disjuntores.estados().get(Disjuntores.SELL));
    }

    @Test
    void flightESellSaoIndependentes() {
        falhar("airlineshub", "GET /flight", 3);
        assertEquals("aberto", disjuntores.estados().get(Disjuntores.FLIGHT));
        assertEquals("fechado", disjuntores.estados().get(Disjuntores.SELL));
        assertEquals("ok", chamadas.executar(prazo(), "airlineshub", "POST /sell", 2500, 1500, () -> "ok"));
    }

    @Test
    void meioAbertoDeixaPassarUmaChamadaDeTesteESucessoFecha() throws Exception {
        falhar("exchange", "GET /convert", 3);
        Thread.sleep(250);
        // A chamada de teste: enquanto ela roda, uma segunda é recusada.
        String r = chamadas.executar(prazo(), "exchange", "GET /convert", 500, 300, () -> {
            assertEquals("meio-aberto", disjuntores.estados().get(Disjuntores.EXCHANGE));
            assertThrows(DisjuntorAbertoException.class,
                    () -> chamadas.executar(prazo(), "exchange", "GET /convert", 500, 300, () -> "segunda"));
            return "teste";
        });
        assertEquals("teste", r);
        assertEquals("fechado", disjuntores.estados().get(Disjuntores.EXCHANGE));
    }

    @Test
    void falhaNoMeioAbertoReabre() throws Exception {
        falhar("airlineshub", "POST /sell", 3);
        Thread.sleep(250);
        falhar("airlineshub", "POST /sell", 1);
        assertEquals("aberto", disjuntores.estados().get(Disjuntores.SELL));
        assertTrue(chamadas.esperaAteTeste("airlineshub", "POST /sell") > 100, "reaberto: o tempo recomeça");
    }

    @Test
    void excecaoInesperadaNaoPrendeALicencaDoMeioAberto() throws Exception {
        falhar("exchange", "GET /convert", 3);
        Thread.sleep(250);
        assertThrows(Error.class, () -> chamadas.executar(prazo(), "exchange", "GET /convert", 500, 300,
                () -> { throw new AssertionError("inesperado"); }));
        assertEquals("ok", chamadas.executar(prazo(), "exchange", "GET /convert", 500, 300, () -> "ok"),
                "a licença foi devolvida");
    }

    @Test
    void desligadoNuncaAbre() {
        Chamadas semDisjuntor = new Chamadas(PRAZOS,
                new Disjuntores(new ParametrosDisjuntor(false, 4, 3, 50, 200, 300, 1)));
        for (int i = 0; i < 10; i++) {
            assertThrows(FalhaDependenciaException.class,
                    () -> semDisjuntor.executar(prazo(), "fidelity", "POST /bonus", 500, 300, timeout()));
        }
        assertEquals(0, semDisjuntor.esperaAteTeste("fidelity", "POST /bonus"));
    }
}
