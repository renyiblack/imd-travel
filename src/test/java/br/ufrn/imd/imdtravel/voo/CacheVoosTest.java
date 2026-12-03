package br.ufrn.imd.imdtravel.voo;

import br.ufrn.imd.imdtravel.client.Mensagens.Voo;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CacheVoosTest {

    @TempDir
    Path pasta;

    private final ObjectMapper json = new ObjectMapper();
    private final Instant t0 = Instant.parse("2026-12-01T10:00:00Z");
    private final Voo imd200 = new Voo("IMD200", "2026-12-05", new BigDecimal("469.50"), 20);

    @Test
    void hitEMissPorPar() throws Exception {
        CacheVoos c = new CacheVoos(pasta.toString(), json);
        c.guardar("IMD200", "2026-12-05", imd200, t0);
        assertEquals(new BigDecimal("469.50"), c.buscar("IMD200", "2026-12-05").orElseThrow().priceUSD());
        assertTrue(c.buscar("IMD200", "2026-12-06").isEmpty());
        assertTrue(c.buscar("IMD100", "2026-12-05").isEmpty());
    }

    @Test
    void sobreviveAoReinicio() throws Exception {
        new CacheVoos(pasta.toString(), json).guardar("IMD200", "2026-12-05", imd200, t0);
        CacheVoos recarregado = new CacheVoos(pasta.toString(), json);
        CacheVoos.VooGuardado v = recarregado.buscar("IMD200", "2026-12-05").orElseThrow();
        assertEquals(new BigDecimal("469.50"), v.priceUSD());
        assertEquals(t0, v.instante());
    }

    @Test
    void arquivoCorrompidoEhTratadoComoVazio() throws Exception {
        Files.writeString(pasta.resolve("voos.json"), "{\"IMD200|2026-12-05\":{\"flight\":");
        assertTrue(new CacheVoos(pasta.toString(), json).buscar("IMD200", "2026-12-05").isEmpty());

        Files.writeString(pasta.resolve("voos.json"),
                "{\"IMD200|2026-12-05\":{\"flight\":\"IMD200\",\"day\":\"2026-12-05\",\"seatsAvailable\":1,\"obtidoEm\":\"2026-12-01T10:00:00Z\"}}");
        assertTrue(new CacheVoos(pasta.toString(), json).buscar("IMD200", "2026-12-05").isEmpty(), "sem priceUSD");
    }

    @Test
    void naoVoltaParaUmPrecoMaisAntigo() throws Exception {
        CacheVoos c = new CacheVoos(pasta.toString(), json);
        c.guardar("IMD200", "2026-12-05", imd200, t0.plusSeconds(10));
        c.guardar("IMD200", "2026-12-05", new Voo("IMD200", "2026-12-05", new BigDecimal("1.00"), 1), t0);
        assertEquals(new BigDecimal("469.50"), c.buscar("IMD200", "2026-12-05").orElseThrow().priceUSD());
    }
}
