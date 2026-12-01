package br.ufrn.imd.imdtravel.web;

import br.ufrn.imd.imdtravel.bonus.OutboxBonus;
import br.ufrn.imd.imdtravel.client.Disjuntores;
import br.ufrn.imd.imdtravel.compra.CompraService;
import br.ufrn.imd.imdtravel.compra.PedidoCompra;
import br.ufrn.imd.imdtravel.compra.PedidoInvalidoException;
import br.ufrn.imd.imdtravel.compra.RespostaCompra;
import br.ufrn.imd.imdtravel.vendas.RegistroVendas;
import br.ufrn.imd.imdtravel.vendas.VendaRegistrada;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
public class ImdTravelController {

    private final Instant inicio = Instant.now();
    private final CompraService compras;
    private final RegistroVendas registro;
    private final OutboxBonus outbox;
    private final Disjuntores disjuntores;

    public ImdTravelController(CompraService compras, RegistroVendas registro, OutboxBonus outbox,
                               Disjuntores disjuntores) {
        this.compras = compras;
        this.registro = registro;
        this.outbox = outbox;
        this.disjuntores = disjuntores;
    }

    /**
     * 0. POST /buyTicket: 201 venda confirmada; 200 venda não confirmada (sale-unconfirmed);
     * 400/404/409 erros do pedido; 500 falha de dependência sem venda.
     */
    @PostMapping("/buyTicket")
    public ResponseEntity<RespostaCompra> buyTicket(@RequestBody(required = false) PedidoCompra pedido,
                                                    @RequestAttribute(name = CorrelacaoFilter.CHEGADA, required = false)
                                                    Long chegadaNanos) {
        if (pedido == null) {
            throw new PedidoInvalidoException();
        }
        pedido.validar();
        RespostaCompra resposta = compras.comprar(pedido, chegadaNanos != null ? chegadaNanos : System.nanoTime());
        return ResponseEntity.status(resposta.vendaConfirmada() ? HttpStatus.CREATED : HttpStatus.OK).body(resposta);
    }

    /** O registro local de vendas, para comparar com o estoque do AirlinesHub. */
    @GetMapping("/sales")
    public List<VendaRegistrada> sales() {
        return registro.listar();
    }

    /**
     * Sinal de vida: verifica de fato o registro de vendas (arquivo, permissão e espaço).
     * Também informa quantos bônus aguardam entrega no outbox e o estado de cada disjuntor, sem
     * afetar o status.
     */
    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        Map<String, Object> corpo = new LinkedHashMap<>();
        String problema = registro.problema();
        corpo.put("status", problema == null ? "ok" : "down");
        corpo.put("uptimeS", Duration.between(inicio, Instant.now()).toSeconds());
        corpo.put("bonusPendentes", outbox.tamanho()); // informativo: não muda o status
        corpo.put("disjuntores", disjuntores.estados()); // informativo: não muda o status
        if (problema != null) {
            corpo.put("reason", problema);
        }
        return ResponseEntity.status(problema == null ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE).body(corpo);
    }
}
