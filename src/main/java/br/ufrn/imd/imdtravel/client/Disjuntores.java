package br.ufrn.imd.imdtravel.client;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig.SlidingWindowType;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Um disjuntor (Resilience4j) por dependência:
 *   airlineshub-flight (GET /flight), airlineshub-sell (POST /sell), exchange (GET /convert) e
 *   fidelity (/bonus em linha, /points e /bonus do worker).
 * /flight e /sell ficam separados porque sofrem falhas diferentes no mesmo serviço.
 *
 * Janela por contagem; abre com a taxa de falha no limiar depois do mínimo de chamadas; fica aberto
 * o tempo configurado e então deixa passar a(s) chamada(s) de teste do meio-aberto: sucesso fecha,
 * falha reabre. A passagem de aberto para meio-aberto acontece na primeira tentativa depois do
 * tempo (não há thread do Resilience4j fazendo isso sozinha).
 */
@Component
public class Disjuntores {

    private static final Logger log = LoggerFactory.getLogger(Disjuntores.class);

    public static final String FLIGHT = "airlineshub-flight";
    public static final String SELL = "airlineshub-sell";
    public static final String EXCHANGE = "exchange";
    public static final String FIDELITY = "fidelity";

    private final ParametrosDisjuntor parametros;
    private final Map<String, CircuitBreaker> disjuntores = new LinkedHashMap<>();
    private final Map<String, Long> abertoDesde = new ConcurrentHashMap<>();

    public Disjuntores(ParametrosDisjuntor parametros) {
        this.parametros = parametros;
        CircuitBreakerRegistry registro = CircuitBreakerRegistry.ofDefaults();
        for (String nome : new String[]{FLIGHT, SELL, EXCHANGE, FIDELITY}) {
            CircuitBreaker cb = registro.circuitBreaker(nome, config(abertoMs(nome)));
            cb.getEventPublisher().onStateTransition(e -> transicao(cb, e.getStateTransition()));
            if (!parametros.ligado()) {
                cb.transitionToDisabledState();
            }
            disjuntores.put(nome, cb);
        }
    }

    private CircuitBreakerConfig config(long abertoMs) {
        return CircuitBreakerConfig.custom()
                .slidingWindowType(SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(parametros.janela())
                .minimumNumberOfCalls(parametros.minimoChamadas())
                .failureRateThreshold(parametros.limiarFalhaPct())
                .waitDurationInOpenState(Duration.ofMillis(abertoMs))
                .permittedNumberOfCallsInHalfOpenState(parametros.chamadasMeioAberto())
                .automaticTransitionFromOpenToHalfOpenEnabled(false)
                .build();
    }

    public long abertoMs(String nome) {
        return FIDELITY.equals(nome) ? parametros.abertoMsFidelity() : parametros.abertoMs();
    }

    /** O disjuntor de uma chamada, pela dependência e pela operação ("GET /flight", "POST /sell"…). */
    public CircuitBreaker para(String dependencia, String operacao) {
        return disjuntores.get(nome(dependencia, operacao));
    }

    public static String nome(String dependencia, String operacao) {
        return switch (dependencia) {
            case "airlineshub" -> operacao.contains("/sell") ? SELL : FLIGHT;
            case "exchange" -> EXCHANGE;
            case "fidelity" -> FIDELITY;
            default -> throw new IllegalArgumentException("dependência sem disjuntor: " + dependencia);
        };
    }

    /**
     * Quanto falta (ms) para o disjuntor admitir a chamada de teste; 0 se não estiver aberto ou se o
     * tempo já passou. Usado por quem trabalha em segundo plano para nem tentar enquanto está aberto.
     */
    public long esperaAteTeste(String nome) {
        CircuitBreaker cb = disjuntores.get(nome);
        if (cb.getState() != CircuitBreaker.State.OPEN) {
            return 0;
        }
        Long desde = abertoDesde.get(nome);
        if (desde == null) {
            return 0;
        }
        long passou = (System.nanoTime() - desde) / 1_000_000;
        return Math.max(0, abertoMs(nome) - passou);
    }

    /** Estado de cada disjuntor, para o /health: fechado, aberto, meio-aberto ou desligado. */
    public Map<String, String> estados() {
        Map<String, String> estados = new LinkedHashMap<>();
        disjuntores.forEach((nome, cb) -> estados.put(nome, estado(cb.getState())));
        return estados;
    }

    static String estado(CircuitBreaker.State s) {
        return switch (s) {
            case CLOSED -> "fechado";
            case OPEN, FORCED_OPEN -> "aberto";
            case HALF_OPEN -> "meio-aberto";
            default -> "desligado";
        };
    }

    private void transicao(CircuitBreaker cb, CircuitBreaker.StateTransition t) {
        String evento = switch (t.getToState()) {
            case OPEN -> "disjuntor.aberto";
            case HALF_OPEN -> "disjuntor.meio_aberto";
            case CLOSED -> "disjuntor.fechado";
            default -> null;
        };
        if (t.getToState() == CircuitBreaker.State.OPEN) {
            abertoDesde.put(cb.getName(), System.nanoTime());
        }
        if (evento == null) {
            return;
        }
        CircuitBreaker.Metrics m = cb.getMetrics();
        log.atWarn().setMessage(evento)
                .addKeyValue("disjuntor", cb.getName())
                .addKeyValue("motivo", estado(t.getFromState()) + " → " + estado(t.getToState()))
                .addKeyValue("taxaFalhaPct", m.getFailureRate())
                .addKeyValue("falhas", m.getNumberOfFailedCalls())
                .addKeyValue("chamadas", m.getNumberOfBufferedCalls())
                .addKeyValue("abertoMs", abertoMs(cb.getName()))
                .log();
    }
}
