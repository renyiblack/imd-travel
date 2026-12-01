package br.ufrn.imd.imdtravel.taxa;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;

/**
 * Parâmetros da taxa de câmbio. Vêm de variáveis de ambiente (application.properties), com o
 * padrão declarado no docker-compose.yml.
 *
 * @param minimo           menor taxa aceita (RATE_MIN)
 * @param maximo           maior taxa aceita (RATE_MAX)
 * @param tentativasExtras novas tentativas do /convert numa compra, se o prazo comportar (CONVERT_RETRIES)
 * @param idadeMaxSec      idade máxima do último valor bom usado numa compra (RATE_MAX_AGE_SEC)
 * @param refreshSec       intervalo da atualização em segundo plano (RATE_REFRESH_SEC)
 */
@ConfigurationProperties("imdtravel.taxa")
public record ParametrosTaxa(
        BigDecimal minimo,
        BigDecimal maximo,
        int tentativasExtras,
        long idadeMaxSec,
        long refreshSec) {
}
