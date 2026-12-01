package br.ufrn.imd.imdtravel;

import br.ufrn.imd.imdtravel.client.Dependencias;
import br.ufrn.imd.imdtravel.client.TimeoutPorChamadaRequestFactory;
import com.sun.net.httpserver.HttpServer;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntFunction;

/**
 * Servidor HTTP local (HttpServer do JDK) para testar contra o cliente HTTP real da aplicação.
 * Cada rota recebe o número da chamada (1, 2, ...) e devolve a resposta a dar.
 */
public class ServidorDeTeste implements AutoCloseable {

    /** pendurar: segura a resposta até {@link #soltar()} (ou 10 s) e então a envia. */
    public record Resposta(int status, String corpo, boolean pendurar) {
        public static Resposta ok(String corpo) {
            return new Resposta(200, corpo, false);
        }

        public static Resposta pendurada(String corpo) {
            return new Resposta(200, corpo, true);
        }

        public static Resposta status(int status) {
            return new Resposta(status, "{}", false);
        }
    }

    private final HttpServer servidor;
    private final CountDownLatch soltar = new CountDownLatch(1);
    private final Map<String, AtomicInteger> chamadas = new ConcurrentHashMap<>();
    private final Map<String, List<String>> cids = new ConcurrentHashMap<>();

    public ServidorDeTeste() throws IOException {
        servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        servidor.setExecutor(Executors.newCachedThreadPool());
        servidor.start();
    }

    public ServidorDeTeste rota(String path, IntFunction<Resposta> resposta) {
        List<String> cidsDaRota = cids.computeIfAbsent(path, p -> new CopyOnWriteArrayList<>());
        AtomicInteger contador = chamadas.computeIfAbsent(path, p -> new AtomicInteger());
        servidor.createContext(path, ex -> {
            String cid = ex.getRequestHeaders().getFirst("X-Correlation-Id");
            cidsDaRota.add(cid == null ? "(sem cabeçalho)" : cid);
            int n = contador.incrementAndGet();
            ex.getRequestBody().readAllBytes();
            Resposta r = resposta.apply(n);
            if (r.pendurar()) {
                try {
                    soltar.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            byte[] b = r.corpo().getBytes(StandardCharsets.UTF_8);
            try {
                ex.getResponseHeaders().set("Content-Type", "application/json");
                ex.sendResponseHeaders(r.status(), b.length);
                ex.getResponseBody().write(b);
            } catch (IOException e) {
                // o cliente já desistiu
            }
            ex.close();
        });
        return this;
    }

    public int chamadas(String path) {
        AtomicInteger c = chamadas.get(path);
        return c == null ? 0 : c.get();
    }

    /** Os X-Correlation-Id recebidos na rota, em ordem. */
    public List<String> cids(String path) {
        return cids.getOrDefault(path, List.of());
    }

    public void soltar() {
        soltar.countDown();
    }

    public String url() {
        return "http://127.0.0.1:" + servidor.getAddress().getPort();
    }

    /** Um RestClient com a mesma fábrica de timeout por chamada da aplicação. */
    public RestClient cliente(String nome, long conexaoMs) {
        return Dependencias.cliente(nome, url(), fabrica(conexaoMs));
    }

    public static TimeoutPorChamadaRequestFactory fabrica(long conexaoMs) {
        return new TimeoutPorChamadaRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(conexaoMs))
                .version(HttpClient.Version.HTTP_1_1)
                .build());
    }

    @Override
    public void close() {
        soltar();
        servidor.stop(0);
    }
}
