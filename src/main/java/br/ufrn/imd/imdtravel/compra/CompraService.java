package br.ufrn.imd.imdtravel.compra;

import br.ufrn.imd.imdtravel.bonus.EntregadorBonus;
import br.ufrn.imd.imdtravel.client.Chamadas;
import br.ufrn.imd.imdtravel.client.FalhaDependenciaException;
import br.ufrn.imd.imdtravel.client.Mensagens.PedidoBonus;
import br.ufrn.imd.imdtravel.client.Mensagens.PedidoVenda;
import br.ufrn.imd.imdtravel.client.Mensagens.Venda;
import br.ufrn.imd.imdtravel.client.TipoFalha;
import br.ufrn.imd.imdtravel.log.Correlacao;
import br.ufrn.imd.imdtravel.prazo.ParametrosPrazo;
import br.ufrn.imd.imdtravel.prazo.Prazo;
import br.ufrn.imd.imdtravel.taxa.ServicoTaxa;
import br.ufrn.imd.imdtravel.taxa.ServicoTaxa.TaxaObtida;
import br.ufrn.imd.imdtravel.vendas.RegistroVendas;
import br.ufrn.imd.imdtravel.vendas.VendaRegistrada;
import br.ufrn.imd.imdtravel.voo.ServicoVoo;
import br.ufrn.imd.imdtravel.voo.ServicoVoo.VooObtido;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * O orquestrador da compra: as quatro chamadas, em ordem, síncronas, dentro do prazo da compra.
 *
 * - Cada chamada tem timeout = min(próprio, restante − margem); sem orçamento, não começa.
 *   O /sell só começa com pelo menos SELL_MIN_BUDGET_MS: depois do prazo, nada é vendido.
 * - Preço (ServicoVoo): /flight ou o cache por (voo, dia) → "flight-cached".
 * - Taxa (ServicoTaxa): só taxa validada; senão o último valor bom com idade máxima → "rate-cached".
 * - /sell enviado e sem resposta: 200 com "sale-unconfirmed", venda gravada como unconfirmed,
 *   sem bônus e sem repetir o /sell (ele não é idempotente).
 * - Venda confirmada: grava a venda ANTES do /bonus; falha do /bonus vira 201 com "bonus-pending".
 *   O bônus que falhou vai para o outbox (EntregadorBonus), entregue depois exatamente uma vez.
 * - Qualquer outra falha antes da venda: 500 rápido, sem efeito (TratadorErros).
 * As respostas 404 do /flight e 409/404 do /sell continuam traduzidas como na Parte 1.
 */
@Service
public class CompraService {

    private static final Logger log = LoggerFactory.getLogger(CompraService.class);

    private final RestClient airlinesHub;
    private final RestClient fidelity;
    private final ServicoVoo voos;
    private final ServicoTaxa taxas;
    private final RegistroVendas registro;
    private final Chamadas chamadas;
    private final ParametrosPrazo parametros;
    private final EntregadorBonus bonus;

    public CompraService(@Qualifier("airlinesHub") RestClient airlinesHub,
                         @Qualifier("fidelity") RestClient fidelity,
                         ServicoVoo voos, ServicoTaxa taxas,
                         RegistroVendas registro, Chamadas chamadas, ParametrosPrazo parametros,
                         EntregadorBonus bonus) {
        this.airlinesHub = airlinesHub;
        this.fidelity = fidelity;
        this.voos = voos;
        this.taxas = taxas;
        this.registro = registro;
        this.chamadas = chamadas;
        this.parametros = parametros;
        this.bonus = bonus;
    }

    /** @param chegadaNanos instante (System.nanoTime) em que a requisição chegou */
    public RespostaCompra comprar(PedidoCompra pedido, long chegadaNanos) {
        long inicio = System.nanoTime();
        Prazo prazo = Prazo.desde(chegadaNanos, parametros.compraMs());
        List<Degradacao> degradacoes = new ArrayList<>();

        // 1. GET /flight → AirlinesHub: preço (ou o preço em cache)
        VooObtido voo = voos.obter(pedido.flight(), pedido.day(), prazo);
        if (voo.doCache()) {
            degradacoes.add(Degradacao.FLIGHT_CACHED);
        }

        // 2. GET /convert → Exchange: taxa validada (ou o último valor bom)
        TaxaObtida taxa = taxas.obter(prazo);
        if (taxa.doCache()) {
            degradacoes.add(Degradacao.RATE_CACHED);
        }

        // Valores calculados antes do /sell: a venda não confirmada também é gravada com eles.
        Valores valores = Valores.calcular(voo.voo().priceUSD(), taxa.rate());

        // 3. POST /sell → AirlinesHub: consome o assento (passo irreversível, nunca repetido)
        Venda venda;
        try {
            venda = chamadas.executar(prazo, "airlineshub", "POST /sell",
                    parametros.sellMs(), parametros.sellMinimoMs(), () -> airlinesHub.post()
                            .uri("/sell")
                            .contentType(MediaType.APPLICATION_JSON)
                            .body(new PedidoVenda(pedido.flight(), pedido.day()))
                            .retrieve()
                            .onStatus(s -> s.value() == 409, (req, res) -> {
                                throw new EsgotadoException();
                            })
                            .onStatus(s -> s.value() == 404, (req, res) -> {
                                throw new NaoEncontradoException();
                            })
                            .body(Venda.class));
        } catch (FalhaDependenciaException e) {
            if (e.tipo() != TipoFalha.ENVIADA_SEM_RESPOSTA) {
                throw e;
            }
            degradacoes.add(Degradacao.SALE_UNCONFIRMED);
            return vendaNaoConfirmada(pedido, valores, taxa, degradacoes, e, inicio);
        }

        registro.gravar(new VendaRegistrada(
                Correlacao.atual(), venda.transactionId(), VendaRegistrada.CONFIRMADA, codigos(degradacoes),
                pedido.flight(), pedido.day(), pedido.user(),
                valores.valueUSD(), valores.valueBRL(), taxa.rate(), taxa.asOf(), Instant.now().toString()));

        // 4. POST /bonus → Fidelity: depois da venda gravada; a falha dele não desfaz a compra
        try {
            chamadas.executar(prazo, "fidelity", "POST /bonus",
                    parametros.bonusMs(), parametros.conexaoMs(), () -> fidelity.post()
                            .uri("/bonus")
                            .contentType(MediaType.APPLICATION_JSON)
                            .body(new PedidoBonus(pedido.user(), valores.bonus()))
                            .retrieve()
                            .toBodilessEntity());
        } catch (RuntimeException e) {
            degradacoes.add(Degradacao.BONUS_PENDING);
            log.atWarn().setMessage("bonus.pendente")
                    .addKeyValue("transactionId", venda.transactionId())
                    .addKeyValue("user", pedido.user())
                    .addKeyValue("bonus", valores.bonus())
                    .addKeyValue("erro", e.getMessage())
                    .log();
            // Qualquer falha, inclusive "não iniciado por falta de prazo": vai para o outbox,
            // que entrega exatamente uma vez (reconciliando pelo cid no /points).
            TipoFalha tipo = e instanceof FalhaDependenciaException f ? f.tipo() : TipoFalha.ENVIADA_SEM_RESPOSTA;
            bonus.registrar(Correlacao.atual(), pedido.user(), valores.bonus(), venda.transactionId(), tipo);
        }

        RespostaCompra resposta = RespostaCompra.de(venda.transactionId(), pedido, valores,
                taxa.rate(), taxa.asOf(), degradacoes);
        log.atInfo().setMessage("compra.concluida")
                .addKeyValue("ms", (System.nanoTime() - inicio) / 1_000_000)
                .addKeyValue("transactionId", venda.transactionId())
                .addKeyValue("flight", pedido.flight())
                .addKeyValue("day", pedido.day())
                .addKeyValue("valueBRL", valores.valueBRL())
                .addKeyValue("degradations", codigos(degradacoes))
                .log();
        return resposta;
    }

    private RespostaCompra vendaNaoConfirmada(PedidoCompra pedido, Valores valores, TaxaObtida taxa,
                                              List<Degradacao> degradacoes, FalhaDependenciaException e,
                                              long inicio) {
        registro.gravar(new VendaRegistrada(
                Correlacao.atual(), null, VendaRegistrada.NAO_CONFIRMADA, codigos(degradacoes),
                pedido.flight(), pedido.day(), pedido.user(),
                valores.valueUSD(), valores.valueBRL(), taxa.rate(), taxa.asOf(), Instant.now().toString()));
        log.atWarn().setMessage("venda.nao_confirmada")
                .addKeyValue("ms", (System.nanoTime() - inicio) / 1_000_000)
                .addKeyValue("flight", pedido.flight())
                .addKeyValue("day", pedido.day())
                .addKeyValue("valueBRL", valores.valueBRL())
                .addKeyValue("degradations", codigos(degradacoes))
                .addKeyValue("erro", e.getMessage())
                .log();
        return RespostaCompra.de(null, pedido, valores, taxa.rate(), taxa.asOf(), degradacoes);
    }

    private static List<String> codigos(List<Degradacao> degradacoes) {
        return degradacoes.stream().map(Degradacao::codigo).toList();
    }
}
