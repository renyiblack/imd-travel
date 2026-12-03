package br.ufrn.imd.imdtravel.vendas;

import java.math.BigDecimal;
import java.util.List;

/**
 * Uma linha do registro local de vendas (GET /sales).
 *
 * status: "confirmed" (o /sell respondeu 201) ou "unconfirmed" (o /sell foi enviado e a resposta
 * não veio; transactionId é null). Linhas gravadas antes da Parte 2 não têm status.
 *
 * degradations: as degradações conhecidas no momento da gravação (flight-cached, rate-cached,
 * sale-unconfirmed). "bonus-pending" não aparece aqui: a venda é gravada antes do /bonus.
 * rateAsOf é o da taxa efetivamente usada (o do valor guardado, quando rate-cached).
 */
public record VendaRegistrada(
        String correlationId,
        String transactionId,
        String status,
        List<String> degradations,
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
