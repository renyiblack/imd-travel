package br.ufrn.imd.imdtravel.client;

import java.math.BigDecimal;

/** Os corpos trocados com as três dependências. */
public final class Mensagens {

    private Mensagens() {
    }

    /** 1. GET /flight → AirlinesHub */
    public record Voo(String flight, String day, BigDecimal priceUSD, int seatsAvailable) {
    }

    // 2. GET /convert → Exchange: lido como JSON genérico e validado em taxa.ValidadorTaxa.

    /** 3. POST /sell → AirlinesHub */
    public record PedidoVenda(String flight, String day) {
    }

    public record Venda(String transactionId, int seatsRemaining) {
    }

    /** 4. POST /bonus → Fidelity */
    public record PedidoBonus(String user, long bonus) {
    }
}
