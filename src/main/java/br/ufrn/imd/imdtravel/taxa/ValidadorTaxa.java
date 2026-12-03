package br.ufrn.imd.imdtravel.taxa;

import com.fasterxml.jackson.databind.JsonNode;

import java.math.BigDecimal;

/**
 * O único critério de aceitação da taxa: o corpo do /convert é lido como JSON genérico e só passa
 * um "rate" que seja NÚMERO JSON finito dentro de [mínimo, máximo], com "asOf" em texto.
 *
 * Rejeita tudo o que a falha Resposta produz (FALHAS.md): 0, negativo, ×10^k e não numérico
 * ("5,50", "NaN", "abc", ""), além de string numérica ("5.50"), null, campo ausente e corpo que
 * não é objeto.
 */
public final class ValidadorTaxa {

    public sealed interface Resultado permits Valida, Rejeitada {
    }

    public record Valida(BigDecimal rate, String asOf) implements Resultado {
    }

    /** @param recebido o "rate" como veio no JSON (para o log), ou uma descrição quando ausente */
    public record Rejeitada(String motivo, String recebido) implements Resultado {
    }

    private final BigDecimal minimo;
    private final BigDecimal maximo;

    public ValidadorTaxa(BigDecimal minimo, BigDecimal maximo) {
        this.minimo = minimo;
        this.maximo = maximo;
    }

    public Resultado validar(JsonNode corpo) {
        if (corpo == null || !corpo.isObject()) {
            return new Rejeitada("corpo não é um objeto JSON", String.valueOf(corpo));
        }
        JsonNode rate = corpo.get("rate");
        if (rate == null || rate.isMissingNode()) {
            return new Rejeitada("rate ausente", "(ausente)");
        }
        if (!rate.isNumber()) {
            return new Rejeitada("rate não é número JSON", rate.toString());
        }
        if (!Double.isFinite(rate.doubleValue())) {
            return new Rejeitada("rate não é finito", rate.toString());
        }
        BigDecimal valor = rate.decimalValue();
        if (valor.compareTo(minimo) < 0 || valor.compareTo(maximo) > 0) {
            return new Rejeitada("rate fora de [" + minimo + ", " + maximo + "]", rate.toString());
        }
        JsonNode asOf = corpo.get("asOf");
        if (asOf == null || !asOf.isTextual() || asOf.asText().isBlank()) {
            return new Rejeitada("asOf ausente ou inválido", rate.toString());
        }
        return new Valida(valor, asOf.asText());
    }
}
