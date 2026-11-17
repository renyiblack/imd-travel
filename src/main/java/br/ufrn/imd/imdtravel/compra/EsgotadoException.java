package br.ufrn.imd.imdtravel.compra;

/** O AirlinesHub respondeu 409 no /sell → 409 { error: "sold-out" }. */
public class EsgotadoException extends RuntimeException {
    public EsgotadoException() {
        super("sold-out");
    }
}
