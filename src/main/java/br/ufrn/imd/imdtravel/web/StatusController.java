package br.ufrn.imd.imdtravel.web;

import br.ufrn.imd.imdtravel.bonus.OutboxBonus;
import br.ufrn.imd.imdtravel.client.Disjuntores;
import br.ufrn.imd.imdtravel.taxa.ParametrosTaxa;
import br.ufrn.imd.imdtravel.taxa.UltimaTaxaBoa;
import br.ufrn.imd.imdtravel.voo.CacheVoos;
import br.ufrn.imd.imdtravel.voo.ParametrosVoo;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * GET /status: o estado dos mecanismos de tolerância a falhas, para observação. Só leitura e sempre
 * 200: quem diz se o IMDTravel está vivo é o /health; aqui se vê em que condição ele está operando.
 *
 * - disjuntores: estado de cada um e, se aberto, quanto falta para a chamada de teste;
 * - bonus: quantos bônus aguardam entrega no outbox;
 * - taxa: o último valor bom guardado, a idade e se ainda pode ser usado numa compra (RATE_MAX_AGE_SEC);
 * - voos: quantos pares (voo, dia) têm preço guardado e a idade máxima aceita (FLIGHT_CACHE_MAX_AGE_SEC).
 */
@RestController
public class StatusController {

    private final Instant inicio;
    private final Disjuntores disjuntores;
    private final OutboxBonus outbox;
    private final UltimaTaxaBoa taxa;
    private final ParametrosTaxa parametrosTaxa;
    private final CacheVoos voos;
    private final ParametrosVoo parametrosVoo;
    private final Clock relogio;

    public StatusController(Disjuntores disjuntores, OutboxBonus outbox, UltimaTaxaBoa taxa,
                            ParametrosTaxa parametrosTaxa, CacheVoos voos, ParametrosVoo parametrosVoo,
                            Clock relogio) {
        this.disjuntores = disjuntores;
        this.outbox = outbox;
        this.taxa = taxa;
        this.parametrosTaxa = parametrosTaxa;
        this.voos = voos;
        this.parametrosVoo = parametrosVoo;
        this.relogio = relogio;
        this.inicio = relogio.instant();
    }

    @GetMapping("/status")
    public Map<String, Object> status() {
        Instant agora = relogio.instant();
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("uptimeS", Duration.between(inicio, agora).toSeconds());

        Map<String, Object> cbs = new LinkedHashMap<>();
        disjuntores.estados().forEach((nome, estado) -> {
            Map<String, Object> cb = new LinkedHashMap<>();
            cb.put("estado", estado);
            if ("aberto".equals(estado)) {
                cb.put("testeEmMs", disjuntores.esperaAteTeste(nome));
            }
            cbs.put(nome, cb);
        });
        corpo.put("disjuntores", cbs);

        corpo.put("bonus", Map.of("pendentes", outbox.tamanho()));

        Map<String, Object> t = new LinkedHashMap<>();
        taxa.atual().ifPresentOrElse(g -> {
            long idade = Duration.between(g.instante(), agora).toSeconds();
            t.put("rate", g.rate());
            t.put("asOf", g.asOf());
            t.put("idadeSec", idade);
            t.put("utilizavel", idade <= parametrosTaxa.idadeMaxSec());
        }, () -> t.put("utilizavel", false));
        t.put("idadeMaxSec", parametrosTaxa.idadeMaxSec());
        corpo.put("taxa", t);

        Map<String, Object> v = new LinkedHashMap<>();
        v.put("paresEmCache", voos.tamanho());
        v.put("idadeMaxSec", parametrosVoo.idadeMaxSec());
        corpo.put("voos", v);
        return corpo;
    }
}
