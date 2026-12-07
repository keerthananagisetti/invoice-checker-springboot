package com.council.invoice;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

import java.time.Clock;

@SpringBootApplication
public class InvoiceCheckerApplication {

    public static void main(String[] args) {
        SpringApplication.run(InvoiceCheckerApplication.class, args);
    }

    /** Injected so tests can fix "today" for the date rules. */
    @Bean
    Clock clock() {
        return Clock.systemDefaultZone();
    }
}
