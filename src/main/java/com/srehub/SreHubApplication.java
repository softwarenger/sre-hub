package com.srehub;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling   // Bildirim gruplama penceresi ve gunluk rapor
public class SreHubApplication {

    public static void main(String[] args) {
        SpringApplication.run(SreHubApplication.class, args);
    }
}
