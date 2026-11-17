package br.ufrn.imd.imdtravel.vendas;

import java.math.BigDecimal;

/** Uma linha do registro local de vendas (GET /sales). */
public record VendaRegistrada(
        String correlationId,
        String transactionId,
        String flight,
        String day,
        String user,
        BigDecimal valueUSD,
        BigDecimal valueBRL,
        BigDecimal rate,
        String ts) {
}
