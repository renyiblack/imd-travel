package br.ufrn.imd.imdtravel.compra;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RespostaCompraTest {

    private final ObjectMapper json = new ObjectMapper();
    private final PedidoCompra pedido = new PedidoCompra("IMD200", "2026-12-05", "ana");
    private final Valores valores = Valores.calcular(new BigDecimal("469.50"), new BigDecimal("5.5"));

    private JsonNode emJson(RespostaCompra r) throws Exception {
        return json.readTree(json.writeValueAsString(r));
    }

    @Test
    void caminhoNormalNaoDeclaraDegradacao() throws Exception {
        RespostaCompra r = RespostaCompra.de("tx-1", pedido, valores, new BigDecimal("5.5"), "2026-12-01T10:00:00Z", List.of());
        assertTrue(r.vendaConfirmada());
        JsonNode j = emJson(r);
        assertFalse(j.get("degraded").asBoolean());
        assertEquals(0, j.get("degradations").size());
        assertEquals("tx-1", j.get("transactionId").asText());
        assertFalse(j.has("vendaConfirmada"));
    }

    @Test
    void vendaNaoConfirmadaNaoTemTransactionIdMasTemOsValores() throws Exception {
        RespostaCompra r = RespostaCompra.de(null, pedido, valores, new BigDecimal("5.5"), "2026-12-01T10:00:00Z",
                List.of(Degradacao.SALE_UNCONFIRMED));
        assertFalse(r.vendaConfirmada());
        JsonNode j = emJson(r);
        assertTrue(j.get("transactionId").isNull());
        assertTrue(j.get("degraded").asBoolean());
        assertEquals("sale-unconfirmed", j.get("degradations").get(0).asText());
        assertEquals(new BigDecimal("2582.25"), j.get("valueBRL").decimalValue());
        assertEquals(469, j.get("bonus").asLong());
    }

    @Test
    void bonusPendenteContinuaSendoVendaConfirmada() throws Exception {
        RespostaCompra r = RespostaCompra.de("tx-2", pedido, valores, new BigDecimal("5.5"), "2026-12-01T10:00:00Z",
                List.of(Degradacao.BONUS_PENDING));
        assertTrue(r.vendaConfirmada());
        JsonNode j = emJson(r);
        assertTrue(j.get("degraded").asBoolean());
        assertEquals("bonus-pending", j.get("degradations").get(0).asText());
    }

    @Test
    void degradacoesCombinadasSaemNaOrdemEmQueAconteceram() throws Exception {
        RespostaCompra r = RespostaCompra.de("tx-3", pedido, valores, new BigDecimal("5.5"), "2026-12-01T09:59:30Z",
                List.of(Degradacao.FLIGHT_CACHED, Degradacao.RATE_CACHED, Degradacao.BONUS_PENDING));
        assertTrue(r.vendaConfirmada());
        JsonNode j = emJson(r);
        assertTrue(j.get("degraded").asBoolean());
        assertEquals("[\"flight-cached\",\"rate-cached\",\"bonus-pending\"]", j.get("degradations").toString());
    }
}
