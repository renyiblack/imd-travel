package br.ufrn.imd.imdtravel.prazo;

import java.util.function.LongSupplier;

/**
 * O prazo de uma compra, contado da chegada da requisição (capturada no CorrelacaoFilter).
 *
 * Cada chamada a uma dependência recebe timeout = min(timeout próprio, restante − margem).
 * Se isso ficar abaixo do mínimo exigido, a chamada não é iniciada: depois do prazo,
 * nenhuma chamada nova começa.
 */
public final class Prazo {

    private final long fimNanos;
    private final LongSupplier relogioNanos;

    public Prazo(long chegadaNanos, long prazoMs, LongSupplier relogioNanos) {
        this.fimNanos = chegadaNanos + prazoMs * 1_000_000;
        this.relogioNanos = relogioNanos;
    }

    public static Prazo desde(long chegadaNanos, long prazoMs) {
        return new Prazo(chegadaNanos, prazoMs, System::nanoTime);
    }

    /** Milissegundos até o fim do prazo (negativo se já passou). */
    public long restanteMs() {
        return Math.floorDiv(fimNanos - relogioNanos.getAsLong(), 1_000_000);
    }

    /**
     * O timeout de uma chamada: min(próprio, restante − margem).
     *
     * @throws ChamadaNaoIniciadaException se o resultado ficar abaixo de minimoMs
     */
    public long timeoutPara(long proprioMs, long margemMs, long minimoMs) {
        long restante = restanteMs();
        long timeout = Math.min(proprioMs, restante - margemMs);
        if (timeout < minimoMs) {
            throw new ChamadaNaoIniciadaException(restante, minimoMs);
        }
        return timeout;
    }
}
