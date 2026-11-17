package br.ufrn.imd.imdtravel.compra;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ValoresTest {

    @Test
    void valorEmReaisEhPrecoVezesTaxaComDuasCasas() {
        Valores v = Valores.calcular(new BigDecimal("350.50"), new BigDecimal("5.4895"));
        assertEquals(new BigDecimal("1924.07"), v.valueBRL());
        assertEquals(new BigDecimal("350.50"), v.valueUSD());
    }

    @Test
    void bonusEhAParteInteiraDoPrecoEmDolar() {
        assertEquals(350, Valores.calcular(new BigDecimal("350.99"), new BigDecimal("5.5")).bonus());
        assertEquals(424, Valores.calcular(new BigDecimal("424.00"), new BigDecimal("5.5")).bonus());
    }

    @Test
    void pedidoSemCampoOuComDiaInvalidoEhRejeitado() {
        assertThrows(PedidoInvalidoException.class, () -> new PedidoCompra("IMD100", null, "ana").validar());
        assertThrows(PedidoInvalidoException.class, () -> new PedidoCompra("IMD100", "2026-12-01", " ").validar());
        assertThrows(PedidoInvalidoException.class, () -> new PedidoCompra("IMD100", "amanha", "ana").validar());
        new PedidoCompra("IMD100", "2026-12-01", "ana").validar();
    }
}
