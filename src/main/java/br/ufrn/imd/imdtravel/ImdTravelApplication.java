package br.ufrn.imd.imdtravel;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Clock;

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class ImdTravelApplication {

    public static void main(String[] args) {
        SpringApplication.run(ImdTravelApplication.class, args);
    }

    /** Relógio de parede para a idade dos caches (instantes gravados no volume sobrevivem a reinícios). */
    @Bean
    Clock relogio() {
        return Clock.systemUTC();
    }
}
