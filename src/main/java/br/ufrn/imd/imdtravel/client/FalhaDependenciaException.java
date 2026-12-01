package br.ufrn.imd.imdtravel.client;

/** Uma chamada a uma dependência falhou; {@link #tipo()} diz se ela pode ter produzido efeito. */
public class FalhaDependenciaException extends RuntimeException {

    private final String dependencia;
    private final String operacao;
    private final TipoFalha tipo;

    public FalhaDependenciaException(String dependencia, String operacao, TipoFalha tipo,
                                     String detalhe, Throwable causa) {
        super(dependencia + " " + operacao + ": " + detalhe, causa);
        this.dependencia = dependencia;
        this.operacao = operacao;
        this.tipo = tipo;
    }

    public String dependencia() {
        return dependencia;
    }

    public String operacao() {
        return operacao;
    }

    public TipoFalha tipo() {
        return tipo;
    }
}
