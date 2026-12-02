package br.ufrn.imd.imdtravel.web;

import br.ufrn.imd.imdtravel.bonus.OutboxBonus;
import br.ufrn.imd.imdtravel.client.Disjuntores;
import br.ufrn.imd.imdtravel.client.Mensagens.Voo;
import br.ufrn.imd.imdtravel.client.ParametrosDisjuntor;
import br.ufrn.imd.imdtravel.taxa.ParametrosTaxa;
import br.ufrn.imd.imdtravel.taxa.UltimaTaxaBoa;
import br.ufrn.imd.imdtravel.voo.CacheVoos;
import br.ufrn.imd.imdtravel.voo.ParametrosVoo;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StatusControllerTest {

    @TempDir
    Path pasta;

    private final ObjectMapper json = new ObjectMapper();
    private final Instant agora = Instant.parse("2026-12-02T10:00:00Z");
    private final Clock relogio = Clock.fixed(agora, ZoneOffset.UTC);
    private final ParametrosTaxa parametrosTaxa = new ParametrosTaxa(
            new BigDecimal("5.0"), new BigDecimal("6.0"), 1, 60, 5);
    private final ParametrosVoo parametrosVoo = new ParametrosVoo(3600, 15_000);

    private StatusController controller(UltimaTaxaBoa taxa, CacheVoos voos) throws Exception {
        Disjuntores disjuntores = new Disjuntores(new ParametrosDisjuntor(true, 4, 3, 50, 10_000, 30_000, 1));
        return new StatusController(disjuntores, new OutboxBonus(pasta.toString(), json), taxa, parametrosTaxa,
                voos, parametrosVoo, relogio);
    }

    @Test
    @SuppressWarnings("unchecked")
    void semNadaGuardadoMostraDisjuntoresFechadosETaxaInutilizavel() throws Exception {
        Map<String, Object> s = controller(new UltimaTaxaBoa(pasta.toString(), json),
                new CacheVoos(pasta.toString(), json)).status();

        Map<String, Map<String, Object>> cbs = (Map<String, Map<String, Object>>) s.get("disjuntores");
        assertEquals(4, cbs.size());
        cbs.values().forEach(cb -> assertEquals("fechado", cb.get("estado")));
        assertEquals(0, ((Map<String, Object>) s.get("bonus")).get("pendentes"));
        assertFalse((Boolean) ((Map<String, Object>) s.get("taxa")).get("utilizavel"));
        assertEquals(0, ((Map<String, Object>) s.get("voos")).get("paresEmCache"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void taxaGuardadaMostraIdadeEValeAteAIdadeMaxima() throws Exception {
        UltimaTaxaBoa taxa = new UltimaTaxaBoa(pasta.toString(), json);
        CacheVoos voos = new CacheVoos(pasta.toString(), json);
        voos.guardar("IMD100", "2026-12-01", new Voo("IMD100", "2026-12-01", new BigDecimal("350.50"), 20),
                agora.minusSeconds(5));

        taxa.guardar(new BigDecimal("5.51"), "2026-12-02T09:59:30Z", agora.minusSeconds(30));
        Map<String, Object> t = (Map<String, Object>) controller(taxa, voos).status().get("taxa");
        assertEquals(30L, t.get("idadeSec"));
        assertTrue((Boolean) t.get("utilizavel"));

        UltimaTaxaBoa velha = new UltimaTaxaBoa(pasta.resolve("velha").toString(), json);
        velha.guardar(new BigDecimal("5.51"), "2026-12-02T09:58:00Z", agora.minusSeconds(61));
        Map<String, Object> s = controller(velha, voos).status();
        assertFalse((Boolean) ((Map<String, Object>) s.get("taxa")).get("utilizavel"));
        assertEquals(1, ((Map<String, Object>) s.get("voos")).get("paresEmCache"));
    }
}
