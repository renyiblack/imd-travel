package br.ufrn.imd.imdtravel.client;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Parâmetros dos disjuntores, comuns aos quatro (airlineshub-flight, airlineshub-sell, exchange,
 * fidelity), com uma única sobrescrita: o tempo em aberto do fidelity. Vêm de variáveis de ambiente
 * (application.properties), com o padrão declarado no docker-compose.yml.
 *
 * @param ligado             false desliga todos os disjuntores (só para medir "sem disjuntor") (CB_ENABLED)
 * @param janela             tamanho da janela, em chamadas (CB_SLIDING_WINDOW)
 * @param minimoChamadas     chamadas na janela antes de avaliar a taxa de falha (CB_MIN_CALLS)
 * @param limiarFalhaPct     taxa de falha que abre o disjuntor, em % (CB_FAILURE_RATE_PCT)
 * @param abertoMs           tempo em aberto antes da chamada de teste (CB_OPEN_MS)
 * @param abertoMsFidelity   tempo em aberto do disjuntor do fidelity (CB_FIDELITY_OPEN_MS)
 * @param chamadasMeioAberto chamadas de teste no meio-aberto (CB_HALF_OPEN_CALLS)
 */
@ConfigurationProperties("imdtravel.disjuntor")
public record ParametrosDisjuntor(
        boolean ligado,
        int janela,
        int minimoChamadas,
        float limiarFalhaPct,
        long abertoMs,
        long abertoMsFidelity,
        int chamadasMeioAberto) {
}
