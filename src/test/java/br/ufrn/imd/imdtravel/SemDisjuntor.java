package br.ufrn.imd.imdtravel;

import br.ufrn.imd.imdtravel.client.Disjuntores;
import br.ufrn.imd.imdtravel.client.ParametrosDisjuntor;

/** Disjuntores desligados, para os testes cujo assunto não é o disjuntor. */
public final class SemDisjuntor {

    private SemDisjuntor() {
    }

    public static Disjuntores disjuntores() {
        return new Disjuntores(new ParametrosDisjuntor(false, 4, 3, 50, 10_000, 30_000, 1));
    }
}
