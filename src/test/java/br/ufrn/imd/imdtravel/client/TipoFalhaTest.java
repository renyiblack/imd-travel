package br.ufrn.imd.imdtravel.client;

import br.ufrn.imd.imdtravel.prazo.ChamadaNaoIniciadaException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;

import java.io.EOFException;
import java.io.IOException;
import java.net.ConnectException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.concurrent.CancellationException;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TipoFalhaTest {

    private static ResourceAccessException es(IOException causa) {
        return new ResourceAccessException("I/O error on POST request: " + causa.getMessage(), causa);
    }

    @Test
    void conexaoRecusadaOuNaoEstabelecidaNaoFoiEnviada() {
        assertEquals(TipoFalha.NAO_ENVIADA, TipoFalha.classificar(es(new ConnectException())));
        assertEquals(TipoFalha.NAO_ENVIADA, TipoFalha.classificar(es(new HttpConnectTimeoutException("HTTP connect timed out"))));
        IOException embrulhada = new IOException("falhou", new ConnectException("Connection refused"));
        assertEquals(TipoFalha.NAO_ENVIADA, TipoFalha.classificar(es(embrulhada)));
    }

    @Test
    void chamadaNaoIniciadaPorFaltaDePrazoNaoFoiEnviada() {
        assertEquals(TipoFalha.NAO_ENVIADA, TipoFalha.classificar(new ChamadaNaoIniciadaException(200, 1500)));
    }

    @Test
    void timeoutDeLeituraEConexaoFechadaSemRespostaForamEnviadas() {
        assertEquals(TipoFalha.ENVIADA_SEM_RESPOSTA, TipoFalha.classificar(es(new HttpTimeoutException("Request timed out"))));
        assertEquals(TipoFalha.ENVIADA_SEM_RESPOSTA,
                TipoFalha.classificar(es(new IOException("HTTP/1.1 header parser received no bytes"))));
        assertEquals(TipoFalha.ENVIADA_SEM_RESPOSTA, TipoFalha.classificar(es(new EOFException("EOF reached while reading"))));
    }

    @Test
    void cancelamentoPeloTimeoutDoSpringFicaNaDuvida() {
        // Visto com o Fidelity parado: o DNS trava, o TimeoutHandler cancela e a exceção sai crua.
        assertEquals(TipoFalha.ENVIADA_SEM_RESPOSTA, TipoFalha.classificar(new CancellationException()));
    }

    @Test
    void respostaComErroHttpOuCorpoIlegivelManteveParte1() {
        assertEquals(TipoFalha.RESPOSTA_COM_ERRO,
                TipoFalha.classificar(HttpServerErrorException.create(HttpStatus.INTERNAL_SERVER_ERROR, "erro", null, null, null)));
        RestClientException ilegivel = new RestClientException("Error while extracting response",
                new HttpMessageNotReadableException("JSON parse error", (org.springframework.http.HttpInputMessage) null));
        assertEquals(TipoFalha.RESPOSTA_COM_ERRO, TipoFalha.classificar(ilegivel));
    }
}
