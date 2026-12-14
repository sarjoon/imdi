package com.pbi.imdi;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(ImdiProperties.class)
public class ImdiApplication {
    public static void main(String[] args) {
        var context = SpringApplication.run(ImdiApplication.class, args);
        System.exit(SpringApplication.exit(context));
    }
}
