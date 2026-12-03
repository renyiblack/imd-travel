package br.ufrn.imd.imdtravel.bonus;

import br.ufrn.imd.imdtravel.persistencia.ArquivoAtomico;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Bônus devidos e ainda não confirmados, por cid, na ordem em que entraram. Ficam em memória e
 * no volume (bonus-pendentes.json, escrita atômica a cada mudança) e são recarregados na subida:
 * sobrevivem ao reinício do IMDTravel.
 *
 * Um arquivo ilegível não é apagado: é renomeado para .corrompido e o outbox começa vazio (ERROR
 * no log), para não perder as pendências em silêncio.
 */
@Component
public class OutboxBonus {

    private static final Logger log = LoggerFactory.getLogger(OutboxBonus.class);

    private final Path arquivo;
    private final ObjectMapper json;
    private final Map<String, Pendencia> pendencias;

    public OutboxBonus(@Value("${imdtravel.sales-dir}") String dir, ObjectMapper json) throws IOException {
        Path pasta = Path.of(dir);
        Files.createDirectories(pasta);
        this.arquivo = pasta.resolve("bonus-pendentes.json");
        this.json = json;
        this.pendencias = carregar();
    }

    private Map<String, Pendencia> carregar() {
        Map<String, Pendencia> mapa = new LinkedHashMap<>();
        if (!Files.exists(arquivo)) {
            return mapa;
        }
        try {
            List<Pendencia> lidas = json.readValue(arquivo.toFile(), new TypeReference<>() {
            });
            for (Pendencia p : lidas) {
                if (p.cid() == null || p.user() == null || p.ultimoTipoFalha() == null) {
                    throw new IOException("pendência incompleta: " + p);
                }
                p.criado(); // valida o instante gravado
                mapa.put(p.cid(), p);
            }
            log.atInfo().setMessage("outbox.carregado").addKeyValue("pendencias", mapa.size()).log();
            return mapa;
        } catch (Exception e) {
            Path copia = arquivo.resolveSibling(arquivo.getFileName() + ".corrompido");
            try {
                Files.move(arquivo, copia, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ignorada) {
                // fica onde está; será sobrescrito na próxima gravação
            }
            log.atError().setMessage("outbox.ignorado")
                    .addKeyValue("erro", e.getClass().getSimpleName() + ": " + e.getMessage())
                    .addKeyValue("copia", copia.toString())
                    .log();
            return new LinkedHashMap<>();
        }
    }

    public synchronized void adicionar(Pendencia p) {
        pendencias.putIfAbsent(p.cid(), p);
        persistir();
    }

    public synchronized void atualizar(Pendencia p) {
        if (pendencias.containsKey(p.cid())) {
            pendencias.put(p.cid(), p);
            persistir();
        }
    }

    /** Marca quando o worker volta a olhar, em todas as pendências, com uma única gravação. */
    public synchronized void marcarProximaTentativa(Instant quando) {
        if (pendencias.isEmpty()) {
            return;
        }
        pendencias.replaceAll((cid, p) -> p.comProximaTentativa(quando));
        persistir();
    }

    public synchronized void remover(String cid) {
        if (pendencias.remove(cid) != null) {
            persistir();
        }
    }

    public synchronized List<Pendencia> listar() {
        return new ArrayList<>(pendencias.values());
    }

    public synchronized int tamanho() {
        return pendencias.size();
    }

    private void persistir() {
        try {
            ArquivoAtomico.gravar(arquivo, json.writeValueAsBytes(new ArrayList<>(pendencias.values())));
        } catch (IOException e) {
            log.atError().setMessage("outbox.nao_gravado").addKeyValue("erro", e.getMessage()).log();
        }
    }
}
