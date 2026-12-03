package br.ufrn.imd.imdtravel.bonus;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Parâmetros da entrega assíncrona do bônus, todos em milissegundos. Vêm de variáveis de
 * ambiente (application.properties), com o padrão declarado no docker-compose.yml.
 *
 * @param intervaloMs    espera entre rodadas e primeira espera depois de uma falha (BONUS_RETRY_MS)
 * @param intervaloMaxMs teto da espera crescente enquanto o Fidelity estiver fora (BONUS_RETRY_MAX_MS)
 * @param assentamentoMs distância mínima entre duas consultas sem o cid antes de reenviar um bônus
 *                       que pode estar em voo (BONUS_SETTLE_MS)
 * @param timeoutMs      timeout do GET /points e do POST /bonus do worker (BONUS_RETRY_TIMEOUT_MS)
 */
@ConfigurationProperties("imdtravel.bonus")
public record ParametrosBonus(long intervaloMs, long intervaloMaxMs, long assentamentoMs, long timeoutMs) {
}
