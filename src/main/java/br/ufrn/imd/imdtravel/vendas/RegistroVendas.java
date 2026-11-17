package br.ufrn.imd.imdtravel.vendas;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Registro local de vendas: um arquivo JSON Lines (uma venda por linha) dentro do volume
 * nomeado montado em SALES_DIR. Sobrevive a reinícios do container.
 *
 * Escrita e leitura são sincronizadas: compras simultâneas não intercalam linhas.
 */
@Component
public class RegistroVendas {

    private final Path arquivo;
    private final ObjectMapper json;

    public RegistroVendas(@Value("${imdtravel.sales-dir}") String dir, ObjectMapper json) throws IOException {
        Path pasta = Path.of(dir);
        Files.createDirectories(pasta);
        this.arquivo = pasta.resolve("sales.jsonl");
        this.json = json;
        if (!Files.exists(arquivo)) {
            Files.createFile(arquivo);
        }
    }

    public synchronized void gravar(VendaRegistrada venda) {
        try {
            String linha = json.writeValueAsString(venda) + "\n";
            Files.writeString(arquivo, linha, StandardCharsets.UTF_8,
                    StandardOpenOption.APPEND, StandardOpenOption.SYNC);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public synchronized List<VendaRegistrada> listar() {
        try {
            List<VendaRegistrada> vendas = new ArrayList<>();
            for (String linha : Files.readAllLines(arquivo, StandardCharsets.UTF_8)) {
                if (!linha.isBlank()) {
                    vendas.add(json.readValue(linha, VendaRegistrada.class));
                }
            }
            return vendas;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Usado pelo /health: o arquivo existe e a pasta aceita escrita? Devolve o motivo, ou null se ok. */
    public String problema() {
        if (!Files.isRegularFile(arquivo)) {
            return "registro de vendas ausente: " + arquivo;
        }
        if (!Files.isReadable(arquivo) || !Files.isWritable(arquivo)) {
            return "registro de vendas sem permissão de leitura/escrita: " + arquivo;
        }
        try {
            if (Files.getFileStore(arquivo).getUsableSpace() < 1024 * 1024) {
                return "menos de 1 MB livre no volume de vendas";
            }
        } catch (IOException e) {
            return "volume de vendas inacessível: " + e.getMessage();
        }
        return null;
    }
}
