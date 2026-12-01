package br.ufrn.imd.imdtravel.compra;

import java.math.BigDecimal;
import java.util.List;

/**
 * Corpo da resposta do POST /buyTicket: 201 com a venda confirmada ou 200 com a venda
 * não confirmada (transactionId null e "sale-unconfirmed" em degradations).
 *
 * degraded é true sempre que degradations não está vazia.
 */
public record RespostaCompra(
        String transactionId,
        String flight,
        String day,
        String user,
        BigDecimal valueUSD,
        BigDecimal valueBRL,
        BigDecimal rate,
        String rateAsOf,
        long bonus,
        boolean degraded,
        List<Degradacao> degradations) {

    public RespostaCompra {
        degradations = List.copyOf(degradations);
        degraded = !degradations.isEmpty();
    }

    public static RespostaCompra de(String transactionId, PedidoCompra pedido, Valores valores,
                                    BigDecimal rate, String rateAsOf, List<Degradacao> degradacoes) {
        return new RespostaCompra(transactionId, pedido.flight(), pedido.day(), pedido.user(),
                valores.valueUSD(), valores.valueBRL(), rate, rateAsOf, valores.bonus(), true, degradacoes);
    }

    /** Venda confirmada pelo AirlinesHub (201)? Senão, a resposta é 200. Não vai no JSON. */
    public boolean vendaConfirmada() {
        return !degradations.contains(Degradacao.SALE_UNCONFIRMED);
    }
}
