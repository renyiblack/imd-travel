package br.ufrn.imd.imdtravel.taxa;

import br.ufrn.imd.imdtravel.taxa.ValidadorTaxa.Rejeitada;
import br.ufrn.imd.imdtravel.taxa.ValidadorTaxa.Resultado;
import br.ufrn.imd.imdtravel.taxa.ValidadorTaxa.Valida;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

class ValidadorTaxaTest {

    private final ValidadorTaxa validador = new ValidadorTaxa(new BigDecimal("5.0"), new BigDecimal("6.0"));
    private final ObjectMapper json = new ObjectMapper();

    private Resultado validar(String corpo) throws Exception {
        return validador.validar(json.readTree(corpo));
    }

    private static String com(String rate) {
        return "{\"rate\":" + rate + ",\"asOf\":\"2026-12-01T10:00:00Z\"}";
    }

    @ParameterizedTest
    @ValueSource(strings = {"5.0", "6.0", "5", "6", "5.4895", "5.5E0", "0.55E1", "5.9999"})
    void aceitaNumeroJsonDentroDaFaixaInclusiveNosLimitesEComExpoente(String rate) throws Exception {
        Valida v = assertInstanceOf(Valida.class, validar(com(rate)));
        assertEquals(0, new BigDecimal(rate).compareTo(v.rate()));
        assertEquals("2026-12-01T10:00:00Z", v.asOf());
    }

    /** Todas as variantes da falha Resposta (FALHAS.md) e os casos-limite. */
    @ParameterizedTest
    @ValueSource(strings = {
            "0", "0.0",                                  // zero
            "-5.4895", "-5.0",                           // sinal trocado
            "5488.4", "5.4884E+6", "5.4884E+9", "5488400000", // ×10^k, k de 3 a 9
            "4.999", "6.001", "1e400",                   // fora da faixa e infinito
            "\"5,50\"", "\"NaN\"", "\"abc\"", "\"\"",    // não numéricos
            "\"5.50\"", "\"5.5\"",                       // número em string
            "null", "true", "[5.5]", "{\"v\":5.5}"})
    void rejeitaQualquerOutraCoisa(String rate) throws Exception {
        assertInstanceOf(Rejeitada.class, validar(com(rate)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"asOf\":\"2026-12-01T10:00:00Z\"}", "[]", "\"5.5\"", "5.5",
            "{\"rate\":5.5}", "{\"rate\":5.5,\"asOf\":\"\"}", "{\"rate\":5.5,\"asOf\":123}"})
    void rejeitaCorpoSemRateOuSemAsOf(String corpo) throws Exception {
        assertInstanceOf(Rejeitada.class, validar(corpo));
    }

    @org.junit.jupiter.api.Test
    void rejeitaCorpoNulo() {
        assertInstanceOf(Rejeitada.class, validador.validar(null));
    }

    @org.junit.jupiter.api.Test
    void registraOValorRecebidoParaOLog() throws Exception {
        Rejeitada r = assertInstanceOf(Rejeitada.class, validar(com("\"NaN\"")));
        assertEquals("\"NaN\"", r.recebido());
    }
}
