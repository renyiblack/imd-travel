package br.ufrn.imd.imdtravel.prazo;

/** O prazo restante não comporta a chamada: ela nem começa (certamente sem efeito). */
public class ChamadaNaoIniciadaException extends RuntimeException {

    private final long restanteMs;
    private final long minimoMs;

    public ChamadaNaoIniciadaException(long restanteMs, long minimoMs) {
        super("não iniciada: restavam " + restanteMs + " ms do prazo, mínimo " + minimoMs + " ms");
        this.restanteMs = restanteMs;
        this.minimoMs = minimoMs;
    }

    public long restanteMs() {
        return restanteMs;
    }

    public long minimoMs() {
        return minimoMs;
    }
}
