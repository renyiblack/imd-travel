package br.ufrn.imd.imdtravel.compra;

import br.ufrn.imd.imdtravel.RelogioDeTeste;
import br.ufrn.imd.imdtravel.SemDisjuntor;
import br.ufrn.imd.imdtravel.bonus.EntregadorBonus;
import br.ufrn.imd.imdtravel.bonus.OutboxBonus;
import br.ufrn.imd.imdtravel.bonus.ParametrosBonus;
import br.ufrn.imd.imdtravel.client.Chamadas;
import br.ufrn.imd.imdtravel.client.Dependencias;
import br.ufrn.imd.imdtravel.client.DisjuntorAbertoException;
import br.ufrn.imd.imdtravel.client.Disjuntores;
import br.ufrn.imd.imdtravel.client.FalhaDependenciaException;
import br.ufrn.imd.imdtravel.client.Mensagens.Voo;
import br.ufrn.imd.imdtravel.client.ParametrosDisjuntor;
import br.ufrn.imd.imdtravel.client.TimeoutPorChamadaRequestFactory;
import br.ufrn.imd.imdtravel.client.TipoFalha;
import br.ufrn.imd.imdtravel.prazo.ParametrosPrazo;
import br.ufrn.imd.imdtravel.taxa.ParametrosTaxa;
import br.ufrn.imd.imdtravel.taxa.ServicoTaxa;
import br.ufrn.imd.imdtravel.taxa.UltimaTaxaBoa;
import br.ufrn.imd.imdtravel.vendas.RegistroVendas;
import br.ufrn.imd.imdtravel.vendas.VendaRegistrada;
import br.ufrn.imd.imdtravel.voo.CacheVoos;
import br.ufrn.imd.imdtravel.voo.ParametrosVoo;
import br.ufrn.imd.imdtravel.voo.ServicoVoo;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * O CompraService contra servidores HTTP locais de verdade (HttpServer do JDK), com o mesmo
 * cliente HTTP da aplicação: os timeouts e a classificação das falhas são os reais.
 *
 * Parâmetros encolhidos para o teste ser rápido: prazo 2000, margem 50, conexão 100,
 * flight 300, convert 300, sell 600 (mínimo 400), bonus 300.
 */
class CompraServiceTest {

    enum Comportamento { NORMAL, PENDURAR, FECHAR_SEM_RESPOSTA }

    private static final ParametrosPrazo PARAMETROS = new ParametrosPrazo(2000, 50, 100, 300, 300, 600, 400, 300);
    private static final ParametrosTaxa TAXA = new ParametrosTaxa(new BigDecimal("5.0"), new BigDecimal("6.0"), 1, 60, 5);
    private static final ParametrosVoo VOO = new ParametrosVoo(3600, 1000);
    private static final ParametrosBonus BONUS = new ParametrosBonus(150, 300, 400, 300);
    private static final PedidoCompra PEDIDO = new PedidoCompra("IMD200", "2026-12-05", "ana");

    @TempDir
    Path pasta;

    private HttpServer servidor;
    private final CountDownLatch soltar = new CountDownLatch(1);
    private volatile Comportamento flight = Comportamento.NORMAL;
    private volatile Comportamento sell = Comportamento.NORMAL;
    private volatile String corpoConvert = "{\"rate\":5.5,\"asOf\":\"2026-12-01T10:00:00Z\"}";
    private final AtomicInteger sells = new AtomicInteger();
    private final AtomicInteger bonus = new AtomicInteger();
    private RegistroVendas registro;
    private CacheVoos cacheVoos;
    private UltimaTaxaBoa ultimaTaxa;
    private OutboxBonus outbox;
    /** Desligados por padrão; os testes do disjuntor trocam por um ligado. */
    private Disjuntores disjuntores = SemDisjuntor.disjuntores();
    /** O worker do bônus não roda aqui (tem testes próprios): só se verifica o que entra no outbox. */
    private final ScheduledThreadPoolExecutor workerParado = new ScheduledThreadPoolExecutor(1) {
        @Override
        public ScheduledFuture<?> schedule(Runnable comando, long atraso, TimeUnit unidade) {
            return null;
        }
    };
    private final RelogioDeTeste relogio = new RelogioDeTeste(Instant.parse("2026-12-01T10:00:00Z"));
    private TimeoutPorChamadaRequestFactory fabrica;

    @BeforeEach
    void subir() throws IOException {
        servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        servidor.setExecutor(Executors.newCachedThreadPool());
        servidor.createContext("/flight", ex -> responder(ex, flight,
                "{\"flight\":\"IMD200\",\"day\":\"2026-12-05\",\"priceUSD\":469.50,\"seatsAvailable\":20}", 200));
        servidor.createContext("/convert", ex -> responder(ex, Comportamento.NORMAL, corpoConvert, 200));
        servidor.createContext("/sell", ex -> {
            sells.incrementAndGet();
            responder(ex, sell, "{\"transactionId\":\"tx-1\",\"seatsRemaining\":19}", 201);
        });
        servidor.createContext("/bonus", ex -> {
            bonus.incrementAndGet();
            responder(ex, Comportamento.NORMAL, "{\"user\":\"ana\",\"totalPoints\":469}", 201);
        });
        servidor.start();
        registro = new RegistroVendas(pasta.toString(), new ObjectMapper());
        cacheVoos = new CacheVoos(pasta.toString(), new ObjectMapper());
        ultimaTaxa = new UltimaTaxaBoa(pasta.toString(), new ObjectMapper());
        outbox = new OutboxBonus(pasta.toString(), new ObjectMapper());
        fabrica = new TimeoutPorChamadaRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(PARAMETROS.conexaoMs()))
                .version(HttpClient.Version.HTTP_1_1)
                .build());
    }

    @AfterEach
    void descer() {
        workerParado.shutdownNow();
        soltar.countDown();
        servidor.stop(0);
    }

    private void responder(HttpExchange ex, Comportamento c, String corpo, int status) throws IOException {
        ex.getRequestBody().readAllBytes();
        switch (c) {
            case PENDURAR -> {
                try {
                    soltar.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                ex.close();
            }
            // Uma exceção no handler faz o HttpServer fechar a conexão sem mandar nenhum byte.
            case FECHAR_SEM_RESPOSTA -> throw new IOException("fecha sem responder");
            case NORMAL -> {
                byte[] b = corpo.getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().set("Content-Type", "application/json");
                ex.sendResponseHeaders(status, b.length);
                ex.getResponseBody().write(b);
                ex.close();
            }
        }
    }

    private CompraService servico(String urlFidelity) {
        String base = "http://127.0.0.1:" + servidor.getAddress().getPort();
        RestClient airlinesHub = Dependencias.cliente("airlineshub", base, fabrica);
        RestClient fidelity = Dependencias.cliente("fidelity", urlFidelity == null ? base : urlFidelity, fabrica);
        Chamadas chamadas = new Chamadas(PARAMETROS, disjuntores);
        return new CompraService(
                airlinesHub,
                fidelity,
                new ServicoVoo(airlinesHub, chamadas, PARAMETROS, VOO, cacheVoos, relogio, tarefa -> { }),
                new ServicoTaxa(Dependencias.cliente("exchange", base, fabrica), chamadas, PARAMETROS, TAXA,
                        ultimaTaxa, relogio),
                registro, chamadas, PARAMETROS,
                new EntregadorBonus(fidelity, chamadas, PARAMETROS, BONUS, outbox, relogio, workerParado));
    }

    private static String portaFechada() throws IOException {
        try (ServerSocket s = new ServerSocket(0)) {
            return "http://127.0.0.1:" + s.getLocalPort();
        }
    }

    private static long ms(long desdeNanos) {
        return (System.nanoTime() - desdeNanos) / 1_000_000;
    }

    @Test
    void caminhoNormalConfirmaGravaECreditaOBonus() {
        RespostaCompra r = servico(null).comprar(PEDIDO, System.nanoTime());

        assertTrue(r.vendaConfirmada());
        assertFalse(r.degraded());
        assertEquals(List.of(), r.degradations());
        assertEquals("tx-1", r.transactionId());
        assertEquals(1, bonus.get());
        assertEquals(0, outbox.tamanho(), "bônus entregue em linha não vai para o outbox");
        List<VendaRegistrada> vendas = registro.listar();
        assertEquals(1, vendas.size());
        assertEquals(VendaRegistrada.CONFIRMADA, vendas.get(0).status());
        assertEquals("tx-1", vendas.get(0).transactionId());
        assertEquals("2026-12-01T10:00:00Z", vendas.get(0).rateAsOf());
    }

    @Test
    void sellSemRespostaViraVendaNaoConfirmadaSemRepetirESemBonus() {
        sell = Comportamento.PENDURAR;
        long t0 = System.nanoTime();
        RespostaCompra r = servico(null).comprar(PEDIDO, t0);

        assertTrue(ms(t0) < PARAMETROS.compraMs(), "respondeu dentro do prazo: " + ms(t0) + " ms");
        assertFalse(r.vendaConfirmada());
        assertNull(r.transactionId());
        assertEquals(List.of(Degradacao.SALE_UNCONFIRMED), r.degradations());
        assertEquals(1, sells.get(), "o /sell não é repetido");
        assertEquals(0, bonus.get(), "venda não confirmada não recebe bônus");
        assertEquals(0, outbox.tamanho(), "venda não confirmada não gera bônus pendente");
        VendaRegistrada v = registro.listar().get(0);
        assertEquals(VendaRegistrada.NAO_CONFIRMADA, v.status());
        assertNull(v.transactionId());
        assertEquals(r.valueBRL(), v.valueBRL());
    }

    @Test
    void conexaoFechadaSemRespostaNoSellTambemEhNaoConfirmada() {
        sell = Comportamento.FECHAR_SEM_RESPOSTA;
        RespostaCompra r = servico(null).comprar(PEDIDO, System.nanoTime());

        assertEquals(List.of(Degradacao.SALE_UNCONFIRMED), r.degradations());
        assertEquals(1, sells.get());
        assertEquals(VendaRegistrada.NAO_CONFIRMADA, registro.listar().get(0).status());
    }

    @Test
    void fidelityForaViraBonusPendenteComAVendaJaGravada() throws IOException {
        RespostaCompra r = servico(portaFechada()).comprar(PEDIDO, System.nanoTime());

        assertTrue(r.vendaConfirmada());
        assertEquals(List.of(Degradacao.BONUS_PENDING), r.degradations());
        assertEquals("tx-1", r.transactionId());
        assertEquals(VendaRegistrada.CONFIRMADA, registro.listar().get(0).status());
        assertEquals(1, outbox.tamanho(), "o bônus foi para o outbox");
        assertEquals(469, outbox.listar().get(0).bonus());
        assertEquals(TipoFalha.NAO_ENVIADA, outbox.listar().get(0).ultimoTipoFalha(), "conexão recusada");
    }

    @Test
    void flightSemRespostaFalhaRapidoSemVender() {
        flight = Comportamento.PENDURAR;
        long t0 = System.nanoTime();
        FalhaDependenciaException e = assertThrows(FalhaDependenciaException.class,
                () -> servico(null).comprar(PEDIDO, t0));

        assertEquals(TipoFalha.ENVIADA_SEM_RESPOSTA, e.tipo());
        assertTrue(ms(t0) < PARAMETROS.flightMs() + 200, "falhou no timeout do /flight: " + ms(t0) + " ms");
        assertEquals(0, sells.get());
        assertTrue(registro.listar().isEmpty());
    }

    @Test
    void semOrcamentoMinimoOSellNemComeca() {
        // A requisição "chegou" há 1580 ms: restam ~420. /flight e /convert cabem (mínimo 100),
        // mas para o /sell sobram ~420 − 50 de margem < 400 exigidos.
        long chegada = System.nanoTime() - Duration.ofMillis(1580).toNanos();
        FalhaDependenciaException e = assertThrows(FalhaDependenciaException.class,
                () -> servico(null).comprar(PEDIDO, chegada));

        assertEquals(TipoFalha.NAO_ENVIADA, e.tipo());
        assertEquals("POST /sell", e.operacao());
        assertEquals(0, sells.get(), "nenhum /sell sem orçamento mínimo");
        assertTrue(registro.listar().isEmpty());
    }

    @Test
    void depoisDoPrazoNenhumaChamadaComeca() {
        long chegada = System.nanoTime() - Duration.ofMillis(2100).toNanos();
        FalhaDependenciaException e = assertThrows(FalhaDependenciaException.class,
                () -> servico(null).comprar(PEDIDO, chegada));

        assertEquals(TipoFalha.NAO_ENVIADA, e.tipo());
        assertEquals("GET /flight", e.operacao());
        assertEquals(0, sells.get());
    }

    @Test
    void flightETaxaDoCacheEBonusPendenteAparecemJuntos() throws IOException {
        cacheVoos.guardar("IMD200", "2026-12-05",
                new Voo("IMD200", "2026-12-05", new BigDecimal("469.50"), 20), relogio.instant());
        ultimaTaxa.guardar(new BigDecimal("5.40"), "2026-12-01T09:59:30Z", relogio.instant());
        relogio.avancar(Duration.ofSeconds(30));
        flight = Comportamento.PENDURAR;
        corpoConvert = "{\"rate\":5488400000,\"asOf\":\"2026-12-01T10:00:00Z\"}";

        RespostaCompra r = servico(portaFechada()).comprar(PEDIDO, System.nanoTime());

        assertTrue(r.vendaConfirmada());
        assertEquals(List.of(Degradacao.FLIGHT_CACHED, Degradacao.RATE_CACHED, Degradacao.BONUS_PENDING),
                r.degradations());
        assertEquals(new BigDecimal("5.40"), r.rate());
        assertEquals("2026-12-01T09:59:30Z", r.rateAsOf());
        assertEquals(new BigDecimal("2535.30"), r.valueBRL());
        VendaRegistrada v = registro.listar().get(0);
        assertEquals(List.of("flight-cached", "rate-cached"), v.degradations(), "bonus-pending vem depois da gravação");
        assertEquals("2026-12-01T09:59:30Z", v.rateAsOf());
        assertEquals(new BigDecimal("5.40"), v.rate());
    }

    @Test
    void taxaInvalidaSemValorGuardadoFalhaAntesDoSell() {
        corpoConvert = "{\"rate\":\"5,50\",\"asOf\":\"2026-12-01T10:00:00Z\"}";
        FalhaDependenciaException e = assertThrows(FalhaDependenciaException.class,
                () -> servico(null).comprar(PEDIDO, System.nanoTime()));

        assertEquals("GET /convert", e.operacao());
        assertEquals(0, sells.get(), "nada consumido");
        assertTrue(registro.listar().isEmpty(), "nada gravado");
    }

    @Test
    void vendaNaoConfirmadaComTaxaDoCacheGuardaAsDuasDegradacoes() {
        ultimaTaxa.guardar(new BigDecimal("5.40"), "2026-12-01T09:59:30Z", relogio.instant());
        corpoConvert = "{\"rate\":0,\"asOf\":\"2026-12-01T10:00:00Z\"}";
        sell = Comportamento.PENDURAR;

        RespostaCompra r = servico(null).comprar(PEDIDO, System.nanoTime());

        assertEquals(List.of(Degradacao.RATE_CACHED, Degradacao.SALE_UNCONFIRMED), r.degradations());
        assertEquals(List.of("rate-cached", "sale-unconfirmed"), registro.listar().get(0).degradations());
    }

    @Test
    void sellEmQuarentenaFalhaRapidoSemVender() {
        disjuntores = new Disjuntores(new ParametrosDisjuntor(true, 4, 3, 50, 10_000, 30_000, 1));
        CompraService servico = servico(null);
        disjuntores.para("airlineshub", "POST /sell").transitionToOpenState();

        long t0 = System.nanoTime();
        FalhaDependenciaException e = assertThrows(FalhaDependenciaException.class,
                () -> servico.comprar(PEDIDO, t0));
        assertTrue(e instanceof DisjuntorAbertoException);
        assertEquals(TipoFalha.NAO_ENVIADA, e.tipo());
        assertTrue(e.getMessage().contains("quarentena"), e.getMessage());
        assertTrue(ms(t0) < 300, "rápido: " + ms(t0) + " ms");
        assertEquals(0, sells.get(), "nada vendido");
        assertTrue(registro.listar().isEmpty());
    }

    @Test
    void fidelityEmQuarentenaViraBonusPendenteSemChamar() {
        disjuntores = new Disjuntores(new ParametrosDisjuntor(true, 4, 3, 50, 10_000, 30_000, 1));
        CompraService servico = servico(null);
        disjuntores.para("fidelity", "POST /bonus").transitionToOpenState();

        RespostaCompra r = servico.comprar(PEDIDO, System.nanoTime());

        assertEquals(List.of(Degradacao.BONUS_PENDING), r.degradations());
        assertEquals(0, bonus.get(), "o Fidelity não foi chamado");
        assertEquals(TipoFalha.NAO_ENVIADA, outbox.listar().get(0).ultimoTipoFalha());
    }
}
