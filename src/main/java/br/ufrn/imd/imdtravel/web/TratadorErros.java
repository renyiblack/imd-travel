package br.ufrn.imd.imdtravel.web;

import br.ufrn.imd.imdtravel.compra.EsgotadoException;
import br.ufrn.imd.imdtravel.compra.NaoEncontradoException;
import br.ufrn.imd.imdtravel.compra.PedidoInvalidoException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/**
 * Traduz exceções em respostas HTTP. Não há recuperação aqui: falha de dependência
 * (qualquer exceção que não seja erro do pedido) vira 500, e pronto.
 */
@RestControllerAdvice
public class TratadorErros {

    private static final Logger log = LoggerFactory.getLogger(TratadorErros.class);

    @ExceptionHandler({PedidoInvalidoException.class, HttpMessageNotReadableException.class,
            HttpMediaTypeNotSupportedException.class})
    ResponseEntity<Map<String, String>> pedidoInvalido(Exception e) {
        log.atInfo().setMessage("compra.rejeitada").addKeyValue("motivo", "invalid-request").log();
        return erro(HttpStatus.BAD_REQUEST, "invalid-request");
    }

    @ExceptionHandler(NaoEncontradoException.class)
    ResponseEntity<Map<String, String>> naoEncontrado() {
        log.atInfo().setMessage("compra.rejeitada").addKeyValue("motivo", "not-found").log();
        return erro(HttpStatus.NOT_FOUND, "not-found");
    }

    @ExceptionHandler(EsgotadoException.class)
    ResponseEntity<Map<String, String>> esgotado() {
        log.atInfo().setMessage("compra.rejeitada").addKeyValue("motivo", "sold-out").log();
        return erro(HttpStatus.CONFLICT, "sold-out");
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Map<String, String>> falha(Exception e) {
        if (e instanceof ErrorResponse doSpring) {
            // Erros do próprio Spring MVC (rota inexistente, método não suportado...): mantém o status dele.
            return ResponseEntity.status(doSpring.getStatusCode()).body(Map.of("error", "invalid-request"));
        }
        log.atError().setMessage("compra.falhou")
                .addKeyValue("erro", e.getClass().getSimpleName() + ": " + e.getMessage())
                .log();
        return erro(HttpStatus.INTERNAL_SERVER_ERROR, "dependency-failure");
    }

    private static ResponseEntity<Map<String, String>> erro(HttpStatus status, String codigo) {
        return ResponseEntity.status(status).body(Map.of("error", codigo));
    }
}
