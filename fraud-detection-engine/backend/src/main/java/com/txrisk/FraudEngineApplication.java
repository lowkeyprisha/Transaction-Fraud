package com.txrisk;

import java.util.TimeZone;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class FraudEngineApplication {

    public static void main(String[] args) {
        // All timestamps are stored and reasoned about in UTC (DATETIME columns carry no zone).
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        SpringApplication.run(FraudEngineApplication.class, args);
    }
}
