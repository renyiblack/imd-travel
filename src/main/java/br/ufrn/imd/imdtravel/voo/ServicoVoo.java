package br.ufrn.imd.imdtravel.voo;

import br.ufrn.imd.imdtravel.client.Chamadas;
import br.ufrn.imd.imdtravel.client.FalhaDependenciaException;
import br.ufrn.imd.imdtravel.client.Mensagens.Voo;
import br.ufrn.imd.imdtravel.client.TipoFalha;
import br.ufrn.imd.imdtravel.compra.NaoEncontradoException;
import br.ufrn.imd.imdtravel.log.Correlacao;
import br.ufrn.imd.imdtravel.prazo.ParametrosPrazo;
import br.ufrn.imd.imdtravel.prazo.Prazo;
import br.ufrn.imd.imdtravel.voo.CacheVoos.VooGuardado;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * Preço do voo (P6): GET /flight dentro do prazo da compra, com cache por (voo, dia).
 *
 * - /flight respondeu: atualiza o cache e segue.
 * - /flight falhou: usa o preço em cache se tiver no máximo FLIGHT_CACHE_MAX_AGE_SEC
 *   ("flight-cached"); sem cache, a falha sobe (500 rápido, sem vender). 404 continua 404.
 * - /flight estourou o timeout: dispara, em segundo plano, UMA requisição separada de
 *   preenchimento por par, com espera de até FLIGHT_FILL_MAX_WAIT_MS. Na falha Tempo, a resposta
 *   certa chega no fim da janela e preenche o cache para as compras seguintes. Só o GET /flight
 *   (somente leitura) tem continuação em segundo plano.
 */
@Service
public class ServicoVoo {

    private static final Logger log = LoggerFactory.getLogger(ServicoVoo.class);
    private static final String DEP = "airlineshub";

    /** O voo usado numa compra; doCache = preço veio do cache. */
    public record VooObtido(Voo voo, boolean doCache) {
    }

    private final RestClient airlinesHub;
    private final Chamadas chamadas;
    private final ParametrosPrazo prazos;
    private final ParametrosVoo parametros;
    private final CacheVoos cache;
    private final Clock relogio;
    private final Executor executor;
    private final Set<String> preenchendo = ConcurrentHashMap.newKeySet();

    @Autowired
    public ServicoVoo(@Qualifier("airlinesHub") RestClient airlinesHub, Chamadas chamadas, ParametrosPrazo prazos,
                      ParametrosVoo parametros, CacheVoos cache, Clock relogio) {
        this(airlinesHub, chamadas, prazos, parametros, cache, relogio,
                Executors.newFixedThreadPool(2, r -> {
                    Thread t = new Thread(r, "imdtravel-preenchimento");
                    t.setDaemon(true);
                    return t;
                }));
    }

    /** Com o executor do preenchimento injetado (testes). */
    public ServicoVoo(RestClient airlinesHub, Chamadas chamadas, ParametrosPrazo prazos, ParametrosVoo parametros,
               CacheVoos cache, Clock relogio, Executor executor) {
        this.airlinesHub = airlinesHub;
        this.chamadas = chamadas;
        this.prazos = prazos;
        this.parametros = parametros;
        this.cache = cache;
        this.relogio = relogio;
        this.executor = executor;
    }

    public VooObtido obter(String flight, String day, Prazo prazo) {
        try {
            Voo voo = buscar(prazo, "GET /flight", prazos.flightMs(), flight, day);
            cache.guardar(flight, day, voo, relogio.instant());
            return new VooObtido(voo, false);
        } catch (FalhaDependenciaException e) {
            if (e.tipo() == TipoFalha.ENVIADA_SEM_RESPOSTA) {
                preencherEmSegundoPlano(flight, day);
            }
            Optional<VooGuardado> guardado = cache.buscar(flight, day);
            if (guardado.isEmpty()) {
                throw new FalhaDependenciaException(DEP, e.operacao(), e.tipo(),
                        semPrefixo(e) + "; sem preço em cache para " + flight + " " + day, e);
            }
            long idade = Duration.between(guardado.get().instante(), relogio.instant()).toSeconds();
            if (idade > parametros.idadeMaxSec()) {
                throw new FalhaDependenciaException(DEP, e.operacao(), e.tipo(),
                        semPrefixo(e) + "; preço em cache com " + idade + " s (máximo " + parametros.idadeMaxSec() + " s)", e);
            }
            log.atWarn().setMessage("voo.cache_usado")
                    .addKeyValue("flight", flight)
                    .addKeyValue("day", day)
                    .addKeyValue("priceUSD", guardado.get().priceUSD())
                    .addKeyValue("idadeSec", idade)
                    .addKeyValue("idadeMaxSec", parametros.idadeMaxSec())
                    .log();
            return new VooObtido(guardado.get().comoVoo(), true);
        }
    }

    /**
     * Uma requisição de preenchimento por par, no máximo: se já houver uma em voo, não dispara
     * outra. É uma requisição separada (a da compra já foi cancelada pelo timeout), com cid
     * próprio derivado do cid da compra que a disparou.
     */
    void preencherEmSegundoPlano(String flight, String day) {
        if (chamadas.esperaAteTeste(DEP, "GET /flight") > 0) {
            return; // disjuntor do /flight aberto: nada de preenchimento enquanto durar a quarentena
        }
        String par = flight + "|" + day;
        if (!preenchendo.add(par)) {
            log.atInfo().setMessage("voo.preenchimento_em_andamento")
                    .addKeyValue("flight", flight).addKeyValue("day", day).log();
            return;
        }
        String cid = Correlacao.atual();
        try {
            executor.execute(() -> {
                MDC.put(Correlacao.MDC_CID, (cid == null ? "voo" : cid) + "-preenchimento");
                long inicio = System.nanoTime();
                try {
                    Voo voo = buscar(Prazo.desde(inicio, parametros.preenchimentoMaxMs()),
                            "GET /flight (preenchimento)", parametros.preenchimentoMaxMs(), flight, day);
                    cache.guardar(flight, day, voo, relogio.instant());
                    log.atInfo().setMessage("voo.preenchido")
                            .addKeyValue("ms", (System.nanoTime() - inicio) / 1_000_000)
                            .addKeyValue("flight", flight)
                            .addKeyValue("day", day)
                            .addKeyValue("priceUSD", voo.priceUSD())
                            .log();
                } catch (RuntimeException e) {
                    log.atWarn().setMessage("voo.preenchimento_falhou")
                            .addKeyValue("ms", (System.nanoTime() - inicio) / 1_000_000)
                            .addKeyValue("flight", flight)
                            .addKeyValue("day", day)
                            .addKeyValue("erro", e.getMessage())
                            .log();
                } finally {
                    preenchendo.remove(par);
                    MDC.remove(Correlacao.MDC_CID);
                }
            });
        } catch (RuntimeException e) {
            preenchendo.remove(par);
            throw e;
        }
    }

    private Voo buscar(Prazo prazo, String operacao, long proprioMs, String flight, String day) {
        return chamadas.executar(prazo, DEP, operacao, proprioMs, prazos.conexaoMs(), () -> airlinesHub.get()
                .uri(u -> u.path("/flight")
                        .queryParam("flight", flight)
                        .queryParam("day", day)
                        .build())
                .retrieve()
                .onStatus(s -> s.value() == 404, (req, res) -> {
                    throw new NaoEncontradoException();
                })
                .body(Voo.class));
    }

    private static String semPrefixo(FalhaDependenciaException e) {
        String prefixo = e.dependencia() + " " + e.operacao() + ": ";
        String m = e.getMessage();
        return m.startsWith(prefixo) ? m.substring(prefixo.length()) : m;
    }
}
