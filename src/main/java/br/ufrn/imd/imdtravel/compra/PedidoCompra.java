package br.ufrn.imd.imdtravel.compra;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;

/** Corpo do POST /buyTicket: { flight, day, user }. */
public record PedidoCompra(String flight, String day, String user) {

    /** Os três campos são obrigatórios e não vazios; day é uma data ISO (aaaa-mm-dd). */
    public void validar() {
        if (vazio(flight) || vazio(day) || vazio(user)) {
            throw new PedidoInvalidoException();
        }
        try {
            LocalDate.parse(day);
        } catch (DateTimeParseException e) {
            throw new PedidoInvalidoException();
        }
    }

    private static boolean vazio(String s) {
        return s == null || s.isBlank();
    }
}
