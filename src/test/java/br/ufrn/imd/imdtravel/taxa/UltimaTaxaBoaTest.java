package br.ufrn.imd.imdtravel.taxa;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UltimaTaxaBoaTest {

    @TempDir
    Path pasta;

    private final ObjectMapper json = new ObjectMapper();
    private final Instant t0 = Instant.parse("2026-12-01T10:00:00Z");

    @Test
    void semArquivoComecaVazia() throws Exception {
        assertTrue(new UltimaTaxaBoa(pasta.toString(), json).atual().isEmpty());
    }

    @Test
    void sobreviveAoReinicio() throws Exception {
        new UltimaTaxaBoa(pasta.toString(), json).guardar(new BigDecimal("5.4895"), "2026-12-01T09:59:58Z", t0);

        UltimaTaxaBoa recarregada = new UltimaTaxaBoa(pasta.toString(), json);
        assertEquals(new BigDecimal("5.4895"), recarregada.atual().orElseThrow().rate());
        assertEquals("2026-12-01T09:59:58Z", recarregada.atual().orElseThrow().asOf());
        assertEquals(t0, recarregada.atual().orElseThrow().instante());
        assertFalse(Files.exists(pasta.resolve("taxa.json.tmp")), "o temporário foi renomeado");
    }

    @Test
    void arquivoCorrompidoEhTratadoComoVazio() throws Exception {
        Files.writeString(pasta.resolve("taxa.json"), "{\"rate\":5.5,\"asOf\":\"x\",\"obtid");
        assertTrue(new UltimaTaxaBoa(pasta.toString(), json).atual().isEmpty());

        Files.writeString(pasta.resolve("taxa.json"), "{\"rate\":5.5,\"asOf\":\"x\",\"obtidaEm\":\"ontem\"}");
        assertTrue(new UltimaTaxaBoa(pasta.toString(), json).atual().isEmpty());
    }

    @Test
    void naoVoltaParaUmValorMaisAntigo() throws Exception {
        UltimaTaxaBoa u = new UltimaTaxaBoa(pasta.toString(), json);
        u.guardar(new BigDecimal("5.50"), "a", t0.plusSeconds(10));
        u.guardar(new BigDecimal("5.40"), "b", t0);
        assertEquals(new BigDecimal("5.50"), u.atual().orElseThrow().rate());
    }
}
