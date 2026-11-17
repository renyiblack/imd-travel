package br.ufrn.imd.imdtravel.web;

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

    public ImdTravelController(CompraService compras, RegistroVendas registro) {
        this.compras = compras;
        this.registro = registro;
    }

    /** 0. POST /buyTicket: 201 compra concluída; 400/404/409 erros do pedido; 500 falha de dependência. */
    @PostMapping("/buyTicket")
    public ResponseEntity<RespostaCompra> buyTicket(@RequestBody(required = false) PedidoCompra pedido) {
        if (pedido == null) {
            throw new PedidoInvalidoException();
        }
        pedido.validar();
        return ResponseEntity.status(HttpStatus.CREATED).body(compras.comprar(pedido));
    }

    /** O registro local de vendas, para comparar com o estoque do AirlinesHub. */
    @GetMapping("/sales")
    public List<VendaRegistrada> sales() {
        return registro.listar();
    }

    /** Sinal de vida: verifica de fato o registro de vendas (arquivo, permissão e espaço). */
    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        Map<String, Object> corpo = new LinkedHashMap<>();
        String problema = registro.problema();
        corpo.put("status", problema == null ? "ok" : "down");
        corpo.put("uptimeS", Duration.between(inicio, Instant.now()).toSeconds());
        if (problema != null) {
            corpo.put("reason", problema);
        }
        return ResponseEntity.status(problema == null ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE).body(corpo);
    }
}
