package br.ufrn.imd.imdtravel.voo;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Parâmetros do cache de preço do voo. Vêm de variáveis de ambiente (application.properties),
 * com o padrão declarado no docker-compose.yml.
 *
 * @param idadeMaxSec        idade máxima do preço em cache usado numa compra (FLIGHT_CACHE_MAX_AGE_SEC)
 * @param preenchimentoMaxMs espera máxima do GET /flight de preenchimento em segundo plano (FLIGHT_FILL_MAX_WAIT_MS)
 */
@ConfigurationProperties("imdtravel.voo")
public record ParametrosVoo(long idadeMaxSec, long preenchimentoMaxMs) {
}
