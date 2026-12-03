package br.ufrn.imd.imdtravel.prazo;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PrazoTest {

    private final AtomicLong agora = new AtomicLong(0);

    private Prazo prazo(long prazoMs) {
        return new Prazo(0, prazoMs, agora::get);
    }

    private void avancar(long ms) {
        agora.addAndGet(ms * 1_000_000);
    }

    @Test
    void comPrazoFolgadoUsaOTimeoutProprio() {
        Prazo p = prazo(4500);
        avancar(100);
        assertEquals(4400, p.restanteMs());
        assertEquals(800, p.timeoutPara(800, 100, 300));
    }

    @Test
    void comPrazoApertadoUsaORestanteMenosAMargem() {
        Prazo p = prazo(4500);
        avancar(3000);
        // restante 1500, margem 100 → 1400 < 2500 próprio
        assertEquals(1400, p.timeoutPara(2500, 100, 300));
    }

    @Test
    void naoIniciaSemOrcamentoMinimo() {
        Prazo p = prazo(4500);
        avancar(3200);
        // restante 1300 − 100 = 1200 < 1500 exigidos pelo /sell
        ChamadaNaoIniciadaException e = assertThrows(ChamadaNaoIniciadaException.class,
                () -> p.timeoutPara(2500, 100, 1500));
        assertEquals(1300, e.restanteMs());
        assertEquals(1500, e.minimoMs());
    }

    @Test
    void depoisDoPrazoNenhumaChamadaComeca() {
        Prazo p = prazo(4500);
        avancar(4600);
        assertEquals(-100, p.restanteMs());
        assertThrows(ChamadaNaoIniciadaException.class, () -> p.timeoutPara(500, 100, 1));
    }
}
