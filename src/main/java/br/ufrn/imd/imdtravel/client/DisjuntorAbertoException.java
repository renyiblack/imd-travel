package br.ufrn.imd.imdtravel.client;

/**
 * O disjuntor da dependência não deixou a chamada começar: certamente sem efeito (NAO_ENVIADA).
 * Os caminhos alternativos (cache, último valor bom, outbox) atuam como em qualquer falha.
 */
public class DisjuntorAbertoException extends FalhaDependenciaException {

    private final String disjuntor;

    public DisjuntorAbertoException(String dependencia, String operacao, String disjuntor, long esperaMs) {
        super(dependencia, operacao, TipoFalha.NAO_ENVIADA,
                "disjuntor " + disjuntor + " aberto: dependência em quarentena"
                        + (esperaMs > 0 ? " por mais " + esperaMs + " ms" : " (chamada de teste em andamento)"),
                null);
        this.disjuntor = disjuntor;
    }

    public String disjuntor() {
        return disjuntor;
    }
}
