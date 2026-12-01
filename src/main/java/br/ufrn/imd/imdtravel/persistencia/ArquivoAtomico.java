package br.ufrn.imd.imdtravel.persistencia;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Escrita atômica de um arquivo pequeno: grava num temporário ao lado e troca pelo destino com
 * um rename atômico. Quem lê vê o arquivo antigo inteiro ou o novo inteiro, nunca um pedaço.
 */
public final class ArquivoAtomico {

    private ArquivoAtomico() {
    }

    public static void gravar(Path destino, byte[] conteudo) throws IOException {
        Path temporario = destino.resolveSibling(destino.getFileName() + ".tmp");
        Files.write(temporario, conteudo);
        Files.move(temporario, destino, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }
}
