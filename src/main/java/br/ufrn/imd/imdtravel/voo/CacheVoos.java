package br.ufrn.imd.imdtravel.voo;

import br.ufrn.imd.imdtravel.client.Mensagens.Voo;
import br.ufrn.imd.imdtravel.persistencia.ArquivoAtomico;
import com.fasterxml.jackson.core.type.TypeReference;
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
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Último preço conhecido de cada par (voo, dia), com o instante em que foi obtido. Fica em memória
 * e no volume (voos.json, escrita atômica), e é recarregado na subida.
 *
 * O preço é determinístico (spec): o cache não fica errado com o tempo. O seatsAvailable guardado
 * é só informativo: quem decide se há assento é o /sell (409).
 */
@Component
public class CacheVoos {

    private static final Logger log = LoggerFactory.getLogger(CacheVoos.class);

    public record VooGuardado(String flight, String day, BigDecimal priceUSD, int seatsAvailable, String obtidoEm) {
        public Instant instante() {
            return Instant.parse(obtidoEm);
        }

        public Voo comoVoo() {
            return new Voo(flight, day, priceUSD, seatsAvailable);
        }
    }

    private final Path arquivo;
    private final ObjectMapper json;
    private final Map<String, VooGuardado> voos;

    public CacheVoos(@Value("${imdtravel.sales-dir}") String dir, ObjectMapper json) throws IOException {
        Path pasta = Path.of(dir);
        Files.createDirectories(pasta);
        this.arquivo = pasta.resolve("voos.json");
        this.json = json;
        this.voos = carregar();
    }

    private static String chave(String flight, String day) {
        return flight + "|" + day;
    }

    private Map<String, VooGuardado> carregar() {
        if (!Files.exists(arquivo)) {
            return new HashMap<>();
        }
        try {
            Map<String, VooGuardado> lidos = json.readValue(arquivo.toFile(), new TypeReference<>() {
            });
            for (VooGuardado v : lidos.values()) {
                if (v.priceUSD() == null) {
                    throw new IOException("priceUSD ausente em " + chave(v.flight(), v.day()));
                }
                v.instante(); // valida o instante gravado
            }
            log.atInfo().setMessage("cache.carregado").addKeyValue("cache", "voos")
                    .addKeyValue("pares", lidos.size()).log();
            return new HashMap<>(lidos);
        } catch (Exception e) {
            log.atWarn().setMessage("cache.ignorado").addKeyValue("cache", "voos")
                    .addKeyValue("erro", e.getClass().getSimpleName() + ": " + e.getMessage()).log();
            return new HashMap<>();
        }
    }

    public synchronized Optional<VooGuardado> buscar(String flight, String day) {
        return Optional.ofNullable(voos.get(chave(flight, day)));
    }

    /** Quantos pares (voo, dia) têm preço guardado. Para o /status. */
    public synchronized int tamanho() {
        return voos.size();
    }

    /** Guarda sob o par pedido (flight, day), que é a mesma chave usada na busca. */
    public synchronized void guardar(String flight, String day, Voo voo, Instant obtidoEm) {
        if (voo == null || voo.priceUSD() == null) {
            return;
        }
        String chave = chave(flight, day);
        VooGuardado anterior = voos.get(chave);
        if (anterior != null && obtidoEm.isBefore(anterior.instante())) {
            return;
        }
        voos.put(chave, new VooGuardado(flight, day, voo.priceUSD(), voo.seatsAvailable(), obtidoEm.toString()));
        try {
            ArquivoAtomico.gravar(arquivo, json.writeValueAsBytes(voos));
        } catch (IOException e) {
            log.atWarn().setMessage("cache.nao_gravado").addKeyValue("cache", "voos")
                    .addKeyValue("erro", e.getMessage()).log();
        }
    }
}
