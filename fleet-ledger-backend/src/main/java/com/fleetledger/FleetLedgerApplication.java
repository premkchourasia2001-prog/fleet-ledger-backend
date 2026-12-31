package com.fleetledger;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class FleetLedgerApplication {
    public static void main(String[] args) {
        SpringApplication.run(FleetLedgerApplication.class, args);
    }
}