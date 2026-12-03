package br.ufrn.imd.imdtravel.client;

import br.ufrn.imd.imdtravel.prazo.ChamadaNaoIniciadaException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;

import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.UnknownHostException;
import java.net.http.HttpConnectTimeoutException;
import java.nio.channels.UnresolvedAddressException;
import java.util.concurrent.CancellationException;

/**
 * Como uma chamada a uma dependência falhou. É o ponto único que decide se o pedido pode ter
 * produzido efeito: só ENVIADA_SEM_RESPOSTA deixa a dúvida (no /sell, vira 200 sale-unconfirmed).
 */
public enum TipoFalha {

    /** Certamente sem efeito: conexão recusada, timeout de conexão, endereço inexistente ou chamada não iniciada. */
    NAO_ENVIADA,

    /** O pedido saiu e a resposta não veio: timeout de leitura, conexão fechada sem resposta. */
    ENVIADA_SEM_RESPOSTA,

    /** Uma resposta chegou, mas com erro HTTP ou corpo ilegível: comportamento da Parte 1. */
    RESPOSTA_COM_ERRO;

    public static TipoFalha classificar(Throwable erro) {
        if (erro instanceof ChamadaNaoIniciadaException) {
            return NAO_ENVIADA;
        }
        // O timeout da chamada estourou e o Spring cancelou a requisição (acontece, por exemplo,
        // com a resolução de DNS travada, que o timeout de conexão não cobre). Não dá para saber
        // em que fase ela estava: na dúvida, "não sei".
        if (erro instanceof CancellationException) {
            return ENVIADA_SEM_RESPOSTA;
        }
        // Toda falha de E/S chega como ResourceAccessException; as outras RestClientException
        // (status de erro, corpo que não desserializa) significam que uma resposta chegou.
        if (erro instanceof RestClientException && !(erro instanceof ResourceAccessException)) {
            return RESPOSTA_COM_ERRO;
        }
        for (Throwable t = erro; t != null; t = t.getCause()) {
            if (t instanceof ConnectException || t instanceof HttpConnectTimeoutException
                    || t instanceof UnknownHostException || t instanceof UnresolvedAddressException
                    || t instanceof NoRouteToHostException) {
                return NAO_ENVIADA;
            }
        }
        // Timeout de leitura, "header parser received no bytes", conexão resetada e qualquer
        // outra E/S: o pedido pode ter chegado. Na dúvida, a resposta honesta é "não sei".
        return ENVIADA_SEM_RESPOSTA;
    }
}
