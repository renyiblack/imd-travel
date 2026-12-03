package br.ufrn.imd.imdtravel.taxa;

import br.ufrn.imd.imdtravel.RelogioDeTeste;
import br.ufrn.imd.imdtravel.ServidorDeTeste;
import br.ufrn.imd.imdtravel.ServidorDeTeste.Resposta;
import br.ufrn.imd.imdtravel.client.Chamadas;
import br.ufrn.imd.imdtravel.client.Disjuntores;
import br.ufrn.imd.imdtravel.client.ParametrosDisjuntor;
import br.ufrn.imd.imdtravel.prazo.ParametrosPrazo;
import br.ufrn.imd.imdtravel.prazo.Prazo;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A taxa com o disjuntor do exchange de verdade: taxa rejeitada abre; aberto → último valor bom, sem chamar. */
class ServicoTaxaDisjuntorTest {

    private static final ParametrosPrazo PRAZOS = new ParametrosPrazo(4500, 100, 300, 800, 500, 2500, 1500, 500);
    private static final ParametrosTaxa TAXA = new ParametrosTaxa(new BigDecimal("5.0"), new BigDecimal("6.0"), 1, 60, 5);

    @TempDir
    Path pasta;

    private ServidorDeTeste exchange;
    private final Disjuntores disjuntores = new Disjuntores(new ParametrosDisjuntor(true, 4, 3, 50, 10_000, 30_000, 1));
    private ServicoTaxa servico;

    @BeforeEach
    void subir() throws Exception {
        exchange = new ServidorDeTeste().rota("/convert",
                n -> Resposta.ok("{\"rate\":0,\"asOf\":\"2026-12-01T10:00:00Z\"}"));
        RelogioDeTeste relogio = new RelogioDeTeste(Instant.parse("2026-12-01T10:00:00Z"));
        UltimaTaxaBoa ultima = new UltimaTaxaBoa(pasta.toString(), new ObjectMapper());
        ultima.guardar(new BigDecimal("5.50"), "2026-12-01T09:59:58Z", relogio.instant());
        servico = new ServicoTaxa(exchange.cliente("exchange", 300), new Chamadas(PRAZOS, disjuntores),
                PRAZOS, TAXA, ultima, relogio);
    }

    @AfterEach
    void descer() {
        exchange.close();
    }

    private Prazo prazo() {
        return Prazo.desde(System.nanoTime(), PRAZOS.compraMs());
    }

    @Test
    void taxasRejeitadasAbremEDepoisNemCompraNemRefreshChamamOExchange() {
        assertTrue(servico.obter(prazo()).doCache()); // 2 chamadas (1 + nova tentativa), ambas rejeitadas
        assertTrue(servico.obter(prazo()).doCache()); // 3ª rejeitada abre; a nova tentativa é recusada
        assertEquals(3, exchange.chamadas("/convert"));
        assertEquals("aberto", disjuntores.estados().get(Disjuntores.EXCHANGE));

        ServicoTaxa.TaxaObtida t = servico.obter(prazo());
        assertTrue(t.doCache(), "aberto → último valor bom");
        assertEquals(new BigDecimal("5.50"), t.rate());
        servico.atualizarEmSegundoPlano();
        assertEquals(3, exchange.chamadas("/convert"), "nem a compra nem o refresh chamaram o Exchange");
    }
}
