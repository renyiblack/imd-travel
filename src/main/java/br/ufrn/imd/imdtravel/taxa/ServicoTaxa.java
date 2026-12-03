package br.ufrn.imd.imdtravel.taxa;

import br.ufrn.imd.imdtravel.client.Chamadas;
import br.ufrn.imd.imdtravel.client.DisjuntorAbertoException;
import br.ufrn.imd.imdtravel.client.FalhaDependenciaException;
import br.ufrn.imd.imdtravel.client.TipoFalha;
import br.ufrn.imd.imdtravel.log.Correlacao;
import br.ufrn.imd.imdtravel.prazo.ParametrosPrazo;
import br.ufrn.imd.imdtravel.prazo.Prazo;
import br.ufrn.imd.imdtravel.taxa.UltimaTaxaBoa.TaxaGuardada;
import br.ufrn.imd.imdtravel.taxa.ValidadorTaxa.Rejeitada;
import br.ufrn.imd.imdtravel.taxa.ValidadorTaxa.Resultado;
import br.ufrn.imd.imdtravel.taxa.ValidadorTaxa.Valida;
import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Ponto único de entrada da taxa de câmbio (P2, P6).
 *
 * Numa compra: chama o /convert e valida; se a taxa for rejeitada ou a chamada falhar, tenta de
 * novo até CONVERT_RETRIES vezes, se o prazo comportar. Sem taxa válida, usa o último valor bom
 * se ele tiver no máximo RATE_MAX_AGE_SEC ("rate-cached"); senão, falha antes do /sell.
 *
 * Em segundo plano, a cada RATE_REFRESH_SEC, busca e valida a taxa para manter o último valor bom
 * fresco. Taxa rejeitada nunca é usada, gravada, devolvida nem guardada.
 */
@Service
public class ServicoTaxa {

    private static final Logger log = LoggerFactory.getLogger(ServicoTaxa.class);
    private static final String DEP = "exchange";
    private static final String OP = "GET /convert";

    /** A taxa usada numa compra; doCache = veio do último valor bom. */
    public record TaxaObtida(BigDecimal rate, String asOf, boolean doCache) {
    }

    private final RestClient exchange;
    private final Chamadas chamadas;
    private final ParametrosPrazo prazos;
    private final ParametrosTaxa parametros;
    private final UltimaTaxaBoa ultima;
    private final ValidadorTaxa validador;
    private final Clock relogio;

    public ServicoTaxa(@Qualifier("exchange") RestClient exchange, Chamadas chamadas, ParametrosPrazo prazos,
                       ParametrosTaxa parametros, UltimaTaxaBoa ultima, Clock relogio) {
        this.exchange = exchange;
        this.chamadas = chamadas;
        this.prazos = prazos;
        this.parametros = parametros;
        this.ultima = ultima;
        this.validador = new ValidadorTaxa(parametros.minimo(), parametros.maximo());
        this.relogio = relogio;
    }

    public TaxaObtida obter(Prazo prazo) {
        String motivo = null;
        for (int tentativa = 1; tentativa <= 1 + parametros.tentativasExtras(); tentativa++) {
            if (tentativa > 1 && !cabeNovaTentativa(prazo)) {
                break;
            }
            try {
                Optional<Valida> valida = buscar(prazo, "compra", tentativa);
                if (valida.isPresent()) {
                    return new TaxaObtida(valida.get().rate(), valida.get().asOf(), false);
                }
                motivo = "taxa recebida rejeitada";
            } catch (DisjuntorAbertoException e) {
                motivo = e.getMessage();
                break; // em quarentena: nova tentativa também seria recusada
            } catch (FalhaDependenciaException e) {
                motivo = e.getMessage();
            }
        }

        Optional<TaxaGuardada> guardada = ultima.atual();
        if (guardada.isPresent()) {
            long idade = Duration.between(guardada.get().instante(), relogio.instant()).toSeconds();
            if (idade <= parametros.idadeMaxSec()) {
                log.atWarn().setMessage("taxa.cache_usada")
                        .addKeyValue("rate", guardada.get().rate())
                        .addKeyValue("rateAsOf", guardada.get().asOf())
                        .addKeyValue("idadeSec", idade)
                        .addKeyValue("idadeMaxSec", parametros.idadeMaxSec())
                        .log();
                return new TaxaObtida(guardada.get().rate(), guardada.get().asOf(), true);
            }
            throw indisponivel(motivo + "; a última taxa válida tem " + idade + " s (máximo "
                    + parametros.idadeMaxSec() + " s)");
        }
        throw indisponivel(motivo + "; nenhuma taxa válida guardada");
    }

    /**
     * Atualização em segundo plano: o /convert é só leitura, então pode ser chamado fora de uma
     * compra. Uma taxa rejeitada aqui não sobrescreve o último valor bom.
     */
    @Scheduled(fixedDelayString = "${imdtravel.taxa.refresh-sec}", timeUnit = TimeUnit.SECONDS)
    public void atualizarEmSegundoPlano() {
        if (chamadas.esperaAteTeste(DEP, OP) > 0) {
            return; // disjuntor aberto: não incomoda o Exchange (quando der a hora, o refresh pode ser a chamada de teste)
        }
        MDC.put(Correlacao.MDC_CID, "taxa-refresh");
        try {
            buscar(Prazo.desde(System.nanoTime(), prazos.convertMs() + prazos.margemMs()), "refresh", 1);
        } catch (RuntimeException e) {
            // Falha já registrada pelo interceptor e por Chamadas; o último valor bom fica como está.
        } finally {
            MDC.remove(Correlacao.MDC_CID);
        }
    }

    /** Uma chamada ao /convert; guarda a taxa se for válida. Vazio = taxa rejeitada. */
    private Optional<Valida> buscar(Prazo prazo, String origem, int tentativa) {
        JsonNode corpo = chamadas.executar(prazo, DEP, OP, prazos.convertMs(), prazos.conexaoMs(),
                () -> exchange.get().uri("/convert").retrieve().body(JsonNode.class),
                resposta -> validador.validar(resposta) instanceof Rejeitada); // taxa rejeitada conta como falha
        Instant obtidaEm = relogio.instant();
        Resultado resultado = validador.validar(corpo);
        if (resultado instanceof Valida v) {
            ultima.guardar(v.rate(), v.asOf(), obtidaEm);
            return Optional.of(v);
        }
        Rejeitada r = (Rejeitada) resultado;
        log.atWarn().setMessage("taxa.rejeitada")
                .addKeyValue("origem", origem)
                .addKeyValue("tentativa", tentativa)
                .addKeyValue("motivo", r.motivo())
                .addKeyValue("recebido", r.recebido())
                .log();
        return Optional.empty();
    }

    /** Nova tentativa só se, depois dela, ainda sobrar o orçamento mínimo do /sell. */
    private boolean cabeNovaTentativa(Prazo prazo) {
        long necessario = prazos.convertMs() + prazos.sellMinimoMs() + 2 * prazos.margemMs();
        return prazo.restanteMs() >= necessario;
    }

    private static FalhaDependenciaException indisponivel(String detalhe) {
        return new FalhaDependenciaException(DEP, OP, TipoFalha.RESPOSTA_COM_ERRO,
                "sem taxa válida (" + detalhe + ")", null);
    }
}
