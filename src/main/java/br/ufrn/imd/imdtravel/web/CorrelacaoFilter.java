package br.ufrn.imd.imdtravel.web;

import br.ufrn.imd.imdtravel.log.Correlacao;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * Para cada requisição recebida: aproveita o X-Correlation-Id do cliente ou gera um,
 * coloca-o no MDC (para todas as linhas de log) e no cabeçalho da resposta, e registra
 * requisicao.recebida e resposta.enviada (com status e duração).
 *
 * O /health só é registrado quando a resposta não é 200, para o healthcheck do compose
 * não afogar o resto do log.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelacaoFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(CorrelacaoFilter.class);

    /** Atributo da requisição com o instante de chegada (System.nanoTime): o início do prazo da compra. */
    public static final String CHEGADA = "imdtravel.chegadaNanos";

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        // Primeira coisa feita com a requisição: o prazo da compra conta a partir daqui.
        req.setAttribute(CHEGADA, System.nanoTime());
        String cid = req.getHeader(Correlacao.HEADER);
        if (cid == null || cid.isBlank()) {
            cid = UUID.randomUUID().toString();
        }
        MDC.put(Correlacao.MDC_CID, cid);
        res.setHeader(Correlacao.HEADER, cid);

        boolean health = "/health".equals(req.getRequestURI());
        long inicio = System.nanoTime();
        if (!health) {
            log.atInfo().setMessage("requisicao.recebida")
                    .addKeyValue("method", req.getMethod())
                    .addKeyValue("path", req.getRequestURI())
                    .log();
        }
        try {
            chain.doFilter(req, res);
        } finally {
            if (!health || res.getStatus() != 200) {
                log.atInfo().setMessage("resposta.enviada")
                        .addKeyValue("ms", (System.nanoTime() - inicio) / 1_000_000)
                        .addKeyValue("method", req.getMethod())
                        .addKeyValue("path", req.getRequestURI())
                        .addKeyValue("status", res.getStatus())
                        .log();
            }
            MDC.remove(Correlacao.MDC_CID);
        }
    }
}
