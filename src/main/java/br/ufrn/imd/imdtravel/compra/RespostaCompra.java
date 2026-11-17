package br.ufrn.imd.imdtravel.compra;

import java.math.BigDecimal;

/** Corpo do 201 do POST /buyTicket. */
public record RespostaCompra(
        String transactionId,
        String flight,
        String day,
        String user,
        BigDecimal valueUSD,
        BigDecimal valueBRL,
        BigDecimal rate,
        String rateAsOf,
        long bonus) {
}
