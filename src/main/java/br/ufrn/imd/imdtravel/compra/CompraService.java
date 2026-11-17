package br.ufrn.imd.imdtravel.compra;

import br.ufrn.imd.imdtravel.client.Mensagens.PedidoBonus;
import br.ufrn.imd.imdtravel.client.Mensagens.PedidoVenda;
import br.ufrn.imd.imdtravel.client.Mensagens.Taxa;
import br.ufrn.imd.imdtravel.client.Mensagens.Venda;
import br.ufrn.imd.imdtravel.client.Mensagens.Voo;
import br.ufrn.imd.imdtravel.log.Correlacao;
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
 * O orquestrador da compra: as quatro chamadas, em ordem, síncronas.
 *
 * Parte 1 (BASELINE): nenhum timeout, nenhuma repetição, nenhum caminho alternativo,
 * nenhum valor padrão. Qualquer falha de dependência sobe como exceção e vira 500.
 * As únicas respostas traduzidas são as que a especificação pede: 404 do /flight
 * (par inexistente) e 409 do /sell (esgotado).
 */
@Service
public class CompraService {

    private static final Logger log = LoggerFactory.getLogger(CompraService.class);

    private final RestClient airlinesHub;
    private final RestClient exchange;
    private final RestClient fidelity;
    private final RegistroVendas registro;

    public CompraService(@Qualifier("airlinesHub") RestClient airlinesHub,
                         @Qualifier("exchange") RestClient exchange,
                         @Qualifier("fidelity") RestClient fidelity,
                         RegistroVendas registro) {
        this.airlinesHub = airlinesHub;
        this.exchange = exchange;
        this.fidelity = fidelity;
        this.registro = registro;
    }

    public RespostaCompra comprar(PedidoCompra pedido) {
        long inicio = System.nanoTime();

        // 1. GET /flight → AirlinesHub: preço e assentos
        Voo voo = airlinesHub.get()
                .uri(u -> u.path("/flight")
                        .queryParam("flight", pedido.flight())
                        .queryParam("day", pedido.day())
                        .build())
                .retrieve()
                .onStatus(s -> s.value() == 404, (req, res) -> {
                    throw new NaoEncontradoException();
                })
                .body(Voo.class);

        // 2. GET /convert → Exchange: taxa de câmbio
        Taxa taxa = exchange.get()
                .uri("/convert")
                .retrieve()
                .body(Taxa.class);

        // 3. POST /sell → AirlinesHub: consome o assento (passo irreversível)
        Venda venda = airlinesHub.post()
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
                .body(Venda.class);

        Valores valores = Valores.calcular(voo.priceUSD(), taxa.rate());

        // 4. POST /bonus → Fidelity: credita os pontos (no caminho crítico, de propósito)
        fidelity.post()
                .uri("/bonus")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new PedidoBonus(pedido.user(), valores.bonus()))
                .retrieve()
                .toBodilessEntity();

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
