package br.ufrn.imd.imdtravel.compra;

import com.fasterxml.jackson.annotation.JsonValue;

/**
 * Catálogo das degradações que uma compra pode declarar no campo "degradations".
 * Para acrescentar uma, basta uma constante nova aqui (o código é o que vai no JSON).
 */
public enum Degradacao {

    /** O /flight falhou: o preço veio do cache, com idade até FLIGHT_CACHE_MAX_AGE_SEC. */
    FLIGHT_CACHED("flight-cached"),

    /** O /convert falhou ou mandou taxa inválida: a taxa (e o rateAsOf) é o último valor bom, com idade até RATE_MAX_AGE_SEC. */
    RATE_CACHED("rate-cached"),

    /** O /sell foi enviado e a resposta não veio: não se sabe se o assento foi vendido (resposta 200). */
    SALE_UNCONFIRMED("sale-unconfirmed"),

    /** Venda confirmada, mas o bônus não foi creditado no Fidelity. */
    BONUS_PENDING("bonus-pending");

    private final String codigo;

    Degradacao(String codigo) {
        this.codigo = codigo;
    }

    @JsonValue
    public String codigo() {
        return codigo;
    }
}
