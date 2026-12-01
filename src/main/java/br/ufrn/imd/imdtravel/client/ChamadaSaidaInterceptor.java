package br.ufrn.imd.imdtravel.client;

import br.ufrn.imd.imdtravel.log.Correlacao;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

import java.io.IOException;
import java.time.Duration;

/**
 * Em toda chamada de saída: propaga o X-Correlation-Id e registra
 * chamada.enviada / chamada.respondida (status e ms) ou chamada.falhou (erro e ms).
 *
 * Não trata nada: a exceção de E/S é registrada e relançada como veio.
 */
public class ChamadaSaidaInterceptor implements ClientHttpRequestInterceptor {

    private static final Logger log = LoggerFactory.getLogger(ChamadaSaidaInterceptor.class);
    private final String dependencia;

    public ChamadaSaidaInterceptor(String dependencia) {
        this.dependencia = dependencia;
    }

    @Override
    public ClientHttpResponse intercept(HttpRequest req, byte[] body, ClientHttpRequestExecution exec)
            throws IOException {
        String cid = Correlacao.atual();
        if (cid != null) {
            req.getHeaders().set(Correlacao.HEADER, cid);
        }
        String path = req.getURI().getRawPath()
                + (req.getURI().getRawQuery() == null ? "" : "?" + req.getURI().getRawQuery());
        Duration timeout = TimeoutPorChamadaRequestFactory.atual();
        log.atInfo().setMessage("chamada.enviada")
                .addKeyValue("dep", dependencia)
                .addKeyValue("method", req.getMethod().name())
                .addKeyValue("path", path)
                .addKeyValue("timeoutMs", timeout == null ? null : timeout.toMillis())
                .log();
        long inicio = System.nanoTime();
        try {
            ClientHttpResponse res = exec.execute(req, body);
            log.atInfo().setMessage("chamada.respondida")
                    .addKeyValue("ms", (System.nanoTime() - inicio) / 1_000_000)
                    .addKeyValue("dep", dependencia)
                    .addKeyValue("method", req.getMethod().name())
                    .addKeyValue("path", path)
                    .addKeyValue("status", res.getStatusCode().value())
                    .log();
            return res;
        } catch (IOException | RuntimeException e) {
            log.atWarn().setMessage("chamada.falhou")
                    .addKeyValue("ms", (System.nanoTime() - inicio) / 1_000_000)
                    .addKeyValue("dep", dependencia)
                    .addKeyValue("method", req.getMethod().name())
                    .addKeyValue("path", path)
                    .addKeyValue("erro", e.getClass().getSimpleName() + ": " + e.getMessage())
                    .log();
            throw e;
        }
    }
}
