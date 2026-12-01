package br.ufrn.imd.imdtravel.taxa;

import br.ufrn.imd.imdtravel.persistencia.ArquivoAtomico;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Optional;

/**
 * A última taxa VÁLIDA obtida do Exchange, com o instante em que foi obtida. Fica em memória e no
 * volume (taxa.json, escrita atômica), e é recarregada na subida: sobrevive ao reinício do
 * IMDTravel que o cenario.sh faz antes das compras.
 *
 * Só recebe taxas que já passaram pelo ValidadorTaxa; nunca troca um valor por outro mais antigo.
 */
@Component
public class UltimaTaxaBoa {

    private static final Logger log = LoggerFactory.getLogger(UltimaTaxaBoa.class);

    public record TaxaGuardada(BigDecimal rate, String asOf, String obtidaEm) {
        public Instant instante() {
            return Instant.parse(obtidaEm);
        }
    }

    private final Path arquivo;
    private final ObjectMapper json;
    private TaxaGuardada atual;

    public UltimaTaxaBoa(@Value("${imdtravel.sales-dir}") String dir, ObjectMapper json) throws IOException {
        Path pasta = Path.of(dir);
        Files.createDirectories(pasta);
        this.arquivo = pasta.resolve("taxa.json");
        this.json = json;
        this.atual = carregar();
    }

    private TaxaGuardada carregar() {
        if (!Files.exists(arquivo)) {
            return null;
        }
        try {
            TaxaGuardada t = json.readValue(arquivo.toFile(), TaxaGuardada.class);
            t.instante(); // valida o instante gravado
            if (t.rate() == null) {
                throw new IOException("rate ausente");
            }
            log.atInfo().setMessage("cache.carregado").addKeyValue("cache", "taxa")
                    .addKeyValue("rate", t.rate()).addKeyValue("obtidaEm", t.obtidaEm()).log();
            return t;
        } catch (Exception e) {
            log.atWarn().setMessage("cache.ignorado").addKeyValue("cache", "taxa")
                    .addKeyValue("erro", e.getClass().getSimpleName() + ": " + e.getMessage()).log();
            return null;
        }
    }

    public synchronized Optional<TaxaGuardada> atual() {
        return Optional.ofNullable(atual);
    }

    public synchronized void guardar(BigDecimal rate, String asOf, Instant obtidaEm) {
        if (atual != null && obtidaEm.isBefore(atual.instante())) {
            return;
        }
        atual = new TaxaGuardada(rate, asOf, obtidaEm.toString());
        try {
            ArquivoAtomico.gravar(arquivo, json.writeValueAsBytes(atual));
        } catch (IOException e) {
            // O valor continua valendo em memória; só a sobrevivência a um reinício fica comprometida.
            log.atWarn().setMessage("cache.nao_gravado").addKeyValue("cache", "taxa")
                    .addKeyValue("erro", e.getMessage()).log();
        }
    }
}
