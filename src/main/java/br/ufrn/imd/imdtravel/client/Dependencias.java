package br.ufrn.imd.imdtravel.client;

import br.ufrn.imd.imdtravel.prazo.ParametrosPrazo;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

/**
 * Um RestClient por dependência, todos sobre o mesmo HttpClient do JDK:
 * timeout de conexão fixo (CONNECT_TIMEOUT_MS) e timeout de leitura definido a cada chamada
 * pelo prazo restante da compra (ver {@link Chamadas}). Nenhuma tentativa extra.
 * O interceptor de correlação e log continua o mesmo da Parte 1.
 */
@Configuration
public class Dependencias {

    @Bean
    ClientHttpRequestFactory fabricaComTimeout(ParametrosPrazo parametros) {
        HttpClient http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(parametros.conexaoMs()))
                // As dependências falam HTTP/1.1; sem isso o cliente tentaria o upgrade para h2c.
                .version(HttpClient.Version.HTTP_1_1)
                .build();
        return new TimeoutPorChamadaRequestFactory(http);
    }

    @Bean
    RestClient airlinesHub(@Value("${imdtravel.airlineshub-url}") String url, ClientHttpRequestFactory fabrica) {
        return cliente("airlineshub", url, fabrica);
    }

    @Bean
    RestClient exchange(@Value("${imdtravel.exchange-url}") String url, ClientHttpRequestFactory fabrica) {
        return cliente("exchange", url, fabrica);
    }

    @Bean
    RestClient fidelity(@Value("${imdtravel.fidelity-url}") String url, ClientHttpRequestFactory fabrica) {
        return cliente("fidelity", url, fabrica);
    }

    public static RestClient cliente(String nome, String url, ClientHttpRequestFactory fabrica) {
        return RestClient.builder()
                .baseUrl(url)
                .requestFactory(fabrica)
                .requestInterceptor(new ChamadaSaidaInterceptor(nome))
                .build();
    }
}
