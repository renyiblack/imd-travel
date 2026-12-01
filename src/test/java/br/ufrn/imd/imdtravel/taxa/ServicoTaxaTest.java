package br.ufrn.imd.imdtravel.taxa;

import br.ufrn.imd.imdtravel.SemDisjuntor;
import br.ufrn.imd.imdtravel.RelogioDeTeste;
import br.ufrn.imd.imdtravel.ServidorDeTeste;
import br.ufrn.imd.imdtravel.ServidorDeTeste.Resposta;
import br.ufrn.imd.imdtravel.client.Chamadas;
import br.ufrn.imd.imdtravel.client.FalhaDependenciaException;
import br.ufrn.imd.imdtravel.prazo.ParametrosPrazo;
import br.ufrn.imd.imdtravel.prazo.Prazo;
import br.ufrn.imd.imdtravel.taxa.ServicoTaxa.TaxaObtida;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServicoTaxaTest {

    private static final ParametrosPrazo PRAZOS = new ParametrosPrazo(4500, 100, 300, 800, 500, 2500, 1500, 500);
    private static final ParametrosTaxa TAXA = new ParametrosTaxa(new BigDecimal("5.0"), new BigDecimal("6.0"), 1, 60, 5);

    @TempDir
    Path pasta;

    private ServidorDeTeste exchange;
    /** Corpos a devolver, em ordem; o último se repete. */
    private final List<String> corpos = new CopyOnWriteArrayList<>();
    private final RelogioDeTeste relogio = new RelogioDeTeste(Instant.parse("2026-12-01T10:00:00Z"));
    private UltimaTaxaBoa ultima;
    private ServicoTaxa servico;

    private static String taxa(String rate) {
        return "{\"rate\":" + rate + ",\"asOf\":\"2026-12-01T09:59:58Z\"}";
    }

    @BeforeEach
    void subir() throws Exception {
        exchange = new ServidorDeTeste().rota("/convert",
                n -> Resposta.ok(corpos.get(Math.min(n, corpos.size()) - 1)));
        ultima = new UltimaTaxaBoa(pasta.toString(), new ObjectMapper());
        servico = new ServicoTaxa(exchange.cliente("exchange", 300), new Chamadas(PRAZOS, SemDisjuntor.disjuntores()), PRAZOS, TAXA, ultima, relogio);
    }

    @AfterEach
    void descer() {
        exchange.close();
    }

    private Prazo prazoCheio() {
        return Prazo.desde(System.nanoTime(), PRAZOS.compraMs());
    }

    @Test
    void taxaValidaEhUsadaEGuardada() {
        corpos.add(taxa("5.4895"));
        TaxaObtida t = servico.obter(prazoCheio());
        assertEquals(new BigDecimal("5.4895"), t.rate());
        assertFalse(t.doCache());
        assertEquals(new BigDecimal("5.4895"), ultima.atual().orElseThrow().rate());
    }

    @Test
    void taxaRejeitadaGanhaUmaNovaTentativa() {
        corpos.addAll(List.of(taxa("0"), taxa("5.51")));
        TaxaObtida t = servico.obter(prazoCheio());
        assertEquals(new BigDecimal("5.51"), t.rate());
        assertFalse(t.doCache());
        assertEquals(2, exchange.chamadas("/convert"));
    }

    @Test
    void semTaxaValidaUsaOUltimoValorBomDentroDaIdade() {
        ultima.guardar(new BigDecimal("5.50"), "2026-12-01T09:59:00Z", relogio.instant());
        corpos.add(taxa("\"abc\""));

        relogio.avancar(Duration.ofSeconds(30));
        TaxaObtida t = servico.obter(prazoCheio());
        assertTrue(t.doCache());
        assertEquals(new BigDecimal("5.50"), t.rate());
        assertEquals("2026-12-01T09:59:00Z", t.asOf(), "rateAsOf é o do valor guardado");
        assertEquals(2, exchange.chamadas("/convert"), "1 chamada + 1 nova tentativa");

        relogio.avancar(Duration.ofSeconds(30)); // idade = 60 = limite
        assertTrue(servico.obter(prazoCheio()).doCache());
    }

    @Test
    void valorBomVelhoDemaisNaoEhUsado() {
        ultima.guardar(new BigDecimal("5.50"), "x", relogio.instant());
        corpos.add(taxa("-5.5"));
        relogio.avancar(Duration.ofSeconds(61));

        FalhaDependenciaException e = assertThrows(FalhaDependenciaException.class, () -> servico.obter(prazoCheio()));
        assertTrue(e.getMessage().contains("61 s (máximo 60 s)"), e.getMessage());
    }

    @Test
    void semNenhumValorBomFalha() {
        corpos.add(taxa("5.4884E+9"));
        FalhaDependenciaException e = assertThrows(FalhaDependenciaException.class, () -> servico.obter(prazoCheio()));
        assertTrue(e.getMessage().contains("nenhuma taxa válida guardada"), e.getMessage());
    }

    @Test
    void semPrazoParaANovaTentativaNaoRepete() {
        corpos.add(taxa("0"));
        ultima.guardar(new BigDecimal("5.50"), "x", relogio.instant());
        // restam ~2000 ms: menos que convert 500 + sell mínimo 1500 + 2 margens de 100
        Prazo apertado = Prazo.desde(System.nanoTime() - Duration.ofMillis(2500).toNanos(), PRAZOS.compraMs());
        assertTrue(servico.obter(apertado).doCache());
        assertEquals(1, exchange.chamadas("/convert"));
    }

    @Test
    void refreshComTaxaRuimNaoSobrescreveOValorBom() {
        ultima.guardar(new BigDecimal("5.50"), "bom", relogio.instant());
        corpos.add(taxa("\"\""));
        relogio.avancar(Duration.ofSeconds(5));
        servico.atualizarEmSegundoPlano();
        assertEquals(new BigDecimal("5.50"), ultima.atual().orElseThrow().rate());
        assertEquals("bom", ultima.atual().orElseThrow().asOf());
    }

    @Test
    void refreshComTaxaBoaAtualiza() {
        ultima.guardar(new BigDecimal("5.50"), "antigo", relogio.instant());
        corpos.add(taxa("5.52"));
        relogio.avancar(Duration.ofSeconds(5));
        servico.atualizarEmSegundoPlano();
        assertEquals(new BigDecimal("5.52"), ultima.atual().orElseThrow().rate());
        assertEquals(relogio.instant(), ultima.atual().orElseThrow().instante());
    }
}
