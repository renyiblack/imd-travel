package br.ufrn.imd.imdtravel.client;

import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.ClientHttpRequest;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.concurrent.Executor;

/**
 * Fábrica de requisições com timeout de leitura por chamada.
 *
 * O JdkClientHttpRequestFactory do Spring tem um único readTimeout por fábrica, copiado para
 * cada requisição na criação. Aqui, cada requisição usa uma fábrica nova (objeto leve) sobre o
 * MESMO HttpClient (conexões e timeout de conexão compartilhados), com o timeout que a chamada
 * em andamento definiu em {@link #definir}. A compra é síncrona numa só thread, então uma
 * ThreadLocal basta.
 *
 * Sem timeout definido, a requisição não teria limite de leitura: por isso toda chamada passa por
 * {@link Chamadas}, que sempre define um.
 */
public class TimeoutPorChamadaRequestFactory implements ClientHttpRequestFactory {

    private static final ThreadLocal<Duration> TIMEOUT = new ThreadLocal<>();

    private final HttpClient http;
    private final Executor executor = new SimpleAsyncTaskExecutor("imdtravel-http-");

    public TimeoutPorChamadaRequestFactory(HttpClient http) {
        this.http = http;
    }

    static void definir(Duration timeout) {
        TIMEOUT.set(timeout);
    }

    static Duration atual() {
        return TIMEOUT.get();
    }

    static void limpar() {
        TIMEOUT.remove();
    }

    @Override
    public ClientHttpRequest createRequest(URI uri, HttpMethod method) throws IOException {
        JdkClientHttpRequestFactory fabrica = new JdkClientHttpRequestFactory(http, executor);
        Duration timeout = TIMEOUT.get();
        if (timeout != null) {
            fabrica.setReadTimeout(timeout);
        }
        return fabrica.createRequest(uri, method);
    }
}
