package br.ufrn.imd.imdtravel.bonus;

import br.ufrn.imd.imdtravel.client.TipoFalha;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OutboxBonusTest {

    @TempDir
    Path pasta;

    private final ObjectMapper json = new ObjectMapper();
    private final Instant t0 = Instant.parse("2026-12-01T10:00:00Z");

    @Test
    void semArquivoComecaVazio() throws Exception {
        assertEquals(0, new OutboxBonus(pasta.toString(), json).tamanho());
    }

    @Test
    void pendenciasSobrevivemAoReinicioERemocaoEhPersistida() throws Exception {
        OutboxBonus o = new OutboxBonus(pasta.toString(), json);
        o.adicionar(Pendencia.nova("cid-1", "ana", 469, "tx-1", TipoFalha.NAO_ENVIADA, t0));
        o.adicionar(Pendencia.nova("cid-2", "ana", 469, "tx-2", TipoFalha.ENVIADA_SEM_RESPOSTA, t0));
        o.atualizar(o.listar().get(1).comPrimeiraConsultaSemCid(t0.plusSeconds(1)));

        OutboxBonus recarregado = new OutboxBonus(pasta.toString(), json);
        assertEquals(2, recarregado.tamanho());
        Pendencia p2 = recarregado.listar().get(1);
        assertEquals("cid-2", p2.cid());
        assertEquals(TipoFalha.ENVIADA_SEM_RESPOSTA, p2.ultimoTipoFalha());
        assertEquals(t0.plusSeconds(1), p2.primeiraConsultaSemCid());
        assertEquals(469, p2.bonus());

        recarregado.remover("cid-1");
        assertEquals(1, new OutboxBonus(pasta.toString(), json).tamanho());
        assertFalse(Files.exists(pasta.resolve("bonus-pendentes.json.tmp")));
    }

    @Test
    void mesmoCidNaoEntraDuasVezes() throws Exception {
        OutboxBonus o = new OutboxBonus(pasta.toString(), json);
        o.adicionar(Pendencia.nova("cid-1", "ana", 469, "tx-1", TipoFalha.NAO_ENVIADA, t0));
        o.adicionar(Pendencia.nova("cid-1", "ana", 469, "tx-1", TipoFalha.NAO_ENVIADA, t0));
        assertEquals(1, o.tamanho());
    }

    @Test
    void arquivoCorrompidoEhGuardadoAParteEOOutboxComecaVazio() throws Exception {
        Files.writeString(pasta.resolve("bonus-pendentes.json"), "[{\"cid\":\"cid-1\",\"user\":");
        assertEquals(0, new OutboxBonus(pasta.toString(), json).tamanho());
        assertTrue(Files.exists(pasta.resolve("bonus-pendentes.json.corrompido")));

        Files.writeString(pasta.resolve("bonus-pendentes.json"), "[{\"cid\":\"cid-1\",\"bonus\":1}]");
        assertEquals(0, new OutboxBonus(pasta.toString(), json).tamanho(), "pendência incompleta");
    }
}
