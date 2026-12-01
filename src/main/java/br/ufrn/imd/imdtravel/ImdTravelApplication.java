package br.ufrn.imd.imdtravel;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class ImdTravelApplication {

    public static void main(String[] args) {
        SpringApplication.run(ImdTravelApplication.class, args);
    }
}
