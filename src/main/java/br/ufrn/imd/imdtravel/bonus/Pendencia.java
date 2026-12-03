package br.ufrn.imd.imdtravel.bonus;

import br.ufrn.imd.imdtravel.client.TipoFalha;

import java.time.Instant;

/**
 * Um bônus devido e ainda não confirmado no Fidelity (uma linha do outbox).
 *
 * @param cid                      cid da compra; é o X-Correlation-Id que o Fidelity grava em entries[].cid
 * @param ultimoTipoFalha          como falhou o último POST: só NAO_ENVIADA permite reenviar sem esperar o assentamento
 * @param proximaTentativaEm       quando o worker volta a olhar (informativo)
 * @param primeiraConsultaSemCidEm primeira consulta respondida, depois do último POST, que não mostrou o cid
 *                                 (estado da reconciliação); null = ainda não houve
 */
public record Pendencia(
        String cid,
        String user,
        long bonus,
        String transactionId,
        String criadoEm,
        int tentativas,
        TipoFalha ultimoTipoFalha,
        String proximaTentativaEm,
        String primeiraConsultaSemCidEm) {

    public static Pendencia nova(String cid, String user, long bonus, String transactionId,
                                 TipoFalha tipo, Instant agora) {
        return new Pendencia(cid, user, bonus, transactionId, agora.toString(), 1, tipo, agora.toString(), null);
    }

    public Instant criado() {
        return Instant.parse(criadoEm);
    }

    public Instant primeiraConsultaSemCid() {
        return primeiraConsultaSemCidEm == null ? null : Instant.parse(primeiraConsultaSemCidEm);
    }

    public Pendencia comPrimeiraConsultaSemCid(Instant quando) {
        return new Pendencia(cid, user, bonus, transactionId, criadoEm, tentativas, ultimoTipoFalha,
                proximaTentativaEm, quando == null ? null : quando.toString());
    }

    public Pendencia comProximaTentativa(Instant quando) {
        return new Pendencia(cid, user, bonus, transactionId, criadoEm, tentativas, ultimoTipoFalha,
                quando.toString(), primeiraConsultaSemCidEm);
    }

    /** Antes de um reenvio: conta a tentativa e marca "em voo" (se o processo cair agora, exige assentamento). */
    public Pendencia emVoo() {
        return new Pendencia(cid, user, bonus, transactionId, criadoEm, tentativas + 1,
                TipoFalha.ENVIADA_SEM_RESPOSTA, proximaTentativaEm, null);
    }

    public Pendencia falhou(TipoFalha tipo) {
        return new Pendencia(cid, user, bonus, transactionId, criadoEm, tentativas, tipo, proximaTentativaEm, null);
    }
}
