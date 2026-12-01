package br.ufrn.imd.imdtravel.vendas;

import java.math.BigDecimal;

/**
 * Uma linha do registro local de vendas (GET /sales).
 *
 * status: "confirmed" (o /sell respondeu 201) ou "unconfirmed" (o /sell foi enviado e a resposta
 * não veio; transactionId é null). Linhas gravadas antes da Parte 2 não têm status.
 */
public record VendaRegistrada(
        String correlationId,
        String transactionId,
        String status,
        String flight,
        String day,
        String user,
        BigDecimal valueUSD,
        BigDecimal valueBRL,
        BigDecimal rate,
        String rateAsOf,
        String ts) {

    public static final String CONFIRMADA = "confirmed";
    public static final String NAO_CONFIRMADA = "unconfirmed";
}
