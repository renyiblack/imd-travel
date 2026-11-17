package br.ufrn.imd.imdtravel.compra;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Os valores de uma compra: o valor em reais é o preço em dólar vezes a taxa
 * (2 casas, arredondamento comercial) e o bônus é a parte inteira do preço em dólar.
 */
public record Valores(BigDecimal valueUSD, BigDecimal valueBRL, long bonus) {

    public static Valores calcular(BigDecimal priceUSD, BigDecimal rate) {
        BigDecimal brl = priceUSD.multiply(rate).setScale(2, RoundingMode.HALF_UP);
        long bonus = priceUSD.setScale(0, RoundingMode.DOWN).longValueExact();
        return new Valores(priceUSD, brl, bonus);
    }
}
