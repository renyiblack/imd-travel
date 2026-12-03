package br.ufrn.imd.imdtravel.prazo;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Parâmetros do prazo e dos timeouts, todos em milissegundos. Vêm de variáveis de ambiente
 * (application.properties), com o padrão declarado no docker-compose.yml.
 *
 * @param compraMs     prazo interno da compra, contado da chegada (PURCHASE_DEADLINE_MS)
 * @param margemMs     reserva depois de cada chamada para o trabalho local que vem em seguida (CALL_MARGIN_MS)
 * @param conexaoMs    timeout de conexão; também é o mínimo para iniciar qualquer chamada (CONNECT_TIMEOUT_MS)
 * @param flightMs     timeout próprio do GET /flight (FLIGHT_TIMEOUT_MS)
 * @param convertMs    timeout próprio do GET /convert (CONVERT_TIMEOUT_MS)
 * @param sellMs       timeout próprio do POST /sell (SELL_TIMEOUT_MS)
 * @param sellMinimoMs orçamento mínimo para iniciar o POST /sell (SELL_MIN_BUDGET_MS)
 * @param bonusMs      timeout próprio do POST /bonus (BONUS_TIMEOUT_MS)
 */
@ConfigurationProperties("imdtravel.prazo")
public record ParametrosPrazo(
        long compraMs,
        long margemMs,
        long conexaoMs,
        long flightMs,
        long convertMs,
        long sellMs,
        long sellMinimoMs,
        long bonusMs) {
}
