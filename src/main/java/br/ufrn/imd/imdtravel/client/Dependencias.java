package br.ufrn.imd.imdtravel.client;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/**
 * Um RestClient por dependência, com a configuração PADRÃO da biblioteca:
 * nenhum timeout, nenhuma tentativa extra, nenhum pool customizado (requisito da Parte 1).
 * A única coisa acrescentada é o interceptor de correlação e log.
 */
@Configuration
public class Dependencias {

    @Bean
    RestClient airlinesHub(@Value("${imdtravel.airlineshub-url}") String url) {
        return cliente("airlineshub", url);
    }

    @Bean
    RestClient exchange(@Value("${imdtravel.exchange-url}") String url) {
        return cliente("exchange", url);
    }

    @Bean
    RestClient fidelity(@Value("${imdtravel.fidelity-url}") String url) {
        return cliente("fidelity", url);
    }

    private static RestClient cliente(String nome, String url) {
        return RestClient.builder()
                .baseUrl(url)
                .requestInterceptor(new ChamadaSaidaInterceptor(nome))
                .build();
    }
}
