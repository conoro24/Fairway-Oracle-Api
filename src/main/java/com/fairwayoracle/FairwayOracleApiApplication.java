package com.fairwayoracle;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class FairwayOracleApiApplication {
    public static void main(String[] args) {
        SpringApplication.run(FairwayOracleApiApplication.class, args);
    }
}
