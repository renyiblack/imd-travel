package br.ufrn.imd.imdtravel.log;

import org.slf4j.MDC;

/** O identificador de correlação da requisição em andamento, guardado no MDC da thread. */
public final class Correlacao {

    public static final String HEADER = "X-Correlation-Id";
    public static final String MDC_CID = "cid";

    private Correlacao() {
    }

    public static String atual() {
        return MDC.get(MDC_CID);
    }
}
