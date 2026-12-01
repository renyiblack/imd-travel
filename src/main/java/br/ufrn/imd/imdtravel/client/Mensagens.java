package br.ufrn.imd.imdtravel.client;

import java.math.BigDecimal;
import java.util.List;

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

    /** 4. POST /bonus → Fidelity (o cid gravado vem do cabeçalho X-Correlation-Id, não do corpo) */
    public record PedidoBonus(String user, long bonus) {
    }

    /** GET /points?user= → Fidelity: usado na reconciliação dos bônus pendentes. */
    public record Pontos(String user, long totalPoints, List<Entrada> entries) {
        public record Entrada(long bonus, String cid, String ts) {
        }
    }
}
