package br.ufrn.imd.imdtravel.client;

import br.ufrn.imd.imdtravel.SemDisjuntor;
import br.ufrn.imd.imdtravel.prazo.ParametrosPrazo;
import br.ufrn.imd.imdtravel.prazo.Prazo;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ChamadasTest {

    private final ParametrosPrazo parametros = new ParametrosPrazo(4500, 100, 300, 800, 500, 2500, 1500, 500);
    private final Chamadas chamadas = new Chamadas(parametros, SemDisjuntor.disjuntores());

    @Test
    void defineOTimeoutDaChamadaPeloPrazoELimpaDepois() {
        Prazo prazo = Prazo.desde(System.nanoTime(), 4500);
        Duration visto = chamadas.executar(prazo, "airlineshub", "GET /flight", 800, 300,
                TimeoutPorChamadaRequestFactory::atual);
        assertEquals(Duration.ofMillis(800), visto);
        assertNull(TimeoutPorChamadaRequestFactory.atual());
    }

    @Test
    void semOrcamentoAChamadaNemEhExecutada() {
        Prazo prazo = Prazo.desde(System.nanoTime() - Duration.ofMillis(3200).toNanos(), 4500);
        AtomicBoolean executou = new AtomicBoolean();
        FalhaDependenciaException e = assertThrows(FalhaDependenciaException.class,
                () -> chamadas.executar(prazo, "airlineshub", "POST /sell", 2500, 1500, () -> {
                    executou.set(true);
                    return null;
                }));
        assertEquals(TipoFalha.NAO_ENVIADA, e.tipo());
        assertFalse(executou.get());
    }

    @Test
    void cancelamentoNoTimeoutViraFalhaClassificada() {
        Prazo prazo = Prazo.desde(System.nanoTime(), 4500);
        FalhaDependenciaException e = assertThrows(FalhaDependenciaException.class,
                () -> chamadas.executar(prazo, "fidelity", "POST /bonus", 500, 300, () -> {
                    throw new CancellationException();
                }));
        assertEquals(TipoFalha.ENVIADA_SEM_RESPOSTA, e.tipo());
        assertEquals("fidelity POST /bonus: sem resposta em 500 ms", e.getMessage());
    }
}
