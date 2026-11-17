package br.ufrn.imd.imdtravel.compra;

/** O AirlinesHub não conhece o par (voo, dia) → 404 { error: "not-found" }. */
public class NaoEncontradoException extends RuntimeException {
    public NaoEncontradoException() {
        super("not-found");
    }
}
