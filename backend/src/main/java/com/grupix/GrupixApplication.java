package com.grupix;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class GrupixApplication {

    public static void main(String[] args) {
        SpringApplication.run(GrupixApplication.class, args);
    }
}
