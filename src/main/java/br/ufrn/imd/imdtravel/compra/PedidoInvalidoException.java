package br.ufrn.imd.imdtravel.compra;

/** Pedido do cliente mal formado → 400 { error: "invalid-request" }. */
public class PedidoInvalidoException extends RuntimeException {
    public PedidoInvalidoException() {
        super("invalid-request");
    }
}
