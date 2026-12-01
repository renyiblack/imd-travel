package br.ufrn.imd.imdtravel.compra;

import br.ufrn.imd.imdtravel.client.Chamadas;
import br.ufrn.imd.imdtravel.client.Mensagens.PedidoBonus;
import br.ufrn.imd.imdtravel.client.Mensagens.PedidoVenda;
import br.ufrn.imd.imdtravel.client.Mensagens.Taxa;
import br.ufrn.imd.imdtravel.client.Mensagens.Venda;
import br.ufrn.imd.imdtravel.client.Mensagens.Voo;
import br.ufrn.imd.imdtravel.log.Correlacao;
import br.ufrn.imd.imdtravel.prazo.ParametrosPrazo;
import br.ufrn.imd.imdtravel.prazo.Prazo;
import br.ufrn.imd.imdtravel.vendas.RegistroVendas;
import br.ufrn.imd.imdtravel.vendas.VendaRegistrada;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.Instant;

/**
 * O orquestrador da compra: as quatro chamadas, em ordem, síncronas, dentro do prazo da compra.
 *
 * Cada chamada tem timeout = min(próprio, restante − margem); sem orçamento, não começa.
 * O /sell só começa com pelo menos SELL_MIN_BUDGET_MS: depois do prazo, nada é vendido.
 * Qualquer falha de dependência sobe como exceção e vira 500 (TratadorErros).
 * As respostas 404 do /flight e 409/404 do /sell continuam traduzidas como na Parte 1.
 */
@Service
public class CompraService {

    private static final Logger log = LoggerFactory.getLogger(CompraService.class);

    private final RestClient airlinesHub;
    private final RestClient exchange;
    private final RestClient fidelity;
    private final RegistroVendas registro;
    private final Chamadas chamadas;
    private final ParametrosPrazo parametros;

    public CompraService(@Qualifier("airlinesHub") RestClient airlinesHub,
                         @Qualifier("exchange") RestClient exchange,
                         @Qualifier("fidelity") RestClient fidelity,
                         RegistroVendas registro, Chamadas chamadas, ParametrosPrazo parametros) {
        this.airlinesHub = airlinesHub;
        this.exchange = exchange;
        this.fidelity = fidelity;
        this.registro = registro;
        this.chamadas = chamadas;
        this.parametros = parametros;
    }

    /** @param chegadaNanos instante (System.nanoTime) em que a requisição chegou */
    public RespostaCompra comprar(PedidoCompra pedido, long chegadaNanos) {
        long inicio = System.nanoTime();
        Prazo prazo = Prazo.desde(chegadaNanos, parametros.compraMs());

        // 1. GET /flight → AirlinesHub: preço e assentos
        Voo voo = chamadas.executar(prazo, "airlineshub", "GET /flight",
                parametros.flightMs(), parametros.conexaoMs(), () -> airlinesHub.get()
                        .uri(u -> u.path("/flight")
                                .queryParam("flight", pedido.flight())
                                .queryParam("day", pedido.day())
                                .build())
                        .retrieve()
                        .onStatus(s -> s.value() == 404, (req, res) -> {
                            throw new NaoEncontradoException();
                        })
                        .body(Voo.class));

        // 2. GET /convert → Exchange: taxa de câmbio
        Taxa taxa = chamadas.executar(prazo, "exchange", "GET /convert",
                parametros.convertMs(), parametros.conexaoMs(), () -> exchange.get()
                        .uri("/convert")
                        .retrieve()
                        .body(Taxa.class));

        // 3. POST /sell → AirlinesHub: consome o assento (passo irreversível, nunca repetido)
        Venda venda = chamadas.executar(prazo, "airlineshub", "POST /sell",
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

        Valores valores = Valores.calcular(voo.priceUSD(), taxa.rate());

        // 4. POST /bonus → Fidelity: credita os pontos (ainda no caminho crítico)
        chamadas.executar(prazo, "fidelity", "POST /bonus",
                parametros.bonusMs(), parametros.conexaoMs(), () -> fidelity.post()
                        .uri("/bonus")
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(new PedidoBonus(pedido.user(), valores.bonus()))
                        .retrieve()
                        .toBodilessEntity());

        RespostaCompra resposta = new RespostaCompra(
                venda.transactionId(), pedido.flight(), pedido.day(), pedido.user(),
                valores.valueUSD(), valores.valueBRL(), taxa.rate(), taxa.asOf(), valores.bonus());

        registro.gravar(new VendaRegistrada(
                Correlacao.atual(), venda.transactionId(), pedido.flight(), pedido.day(), pedido.user(),
                valores.valueUSD(), valores.valueBRL(), taxa.rate(), Instant.now().toString()));

        log.atInfo().setMessage("compra.concluida")
                .addKeyValue("ms", (System.nanoTime() - inicio) / 1_000_000)
                .addKeyValue("transactionId", venda.transactionId())
                .addKeyValue("flight", pedido.flight())
                .addKeyValue("day", pedido.day())
                .addKeyValue("valueBRL", valores.valueBRL())
                .log();
        return resposta;
    }
}
