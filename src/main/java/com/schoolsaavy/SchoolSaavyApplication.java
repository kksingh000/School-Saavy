package com.schoolsaavy;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * SchoolSaavy API — Spring Boot migration of the Laravel 12 backend.
 *
 * <p>See {@code docs/MIGRATION-ANALYSIS.md} for the source-system inventory and
 * {@code docs/DECISIONS.md} for every intentional deviation from PHP behaviour.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
@EnableAsync
public class SchoolSaavyApplication {

    public static void main(String[] args) {
        SpringApplication.run(SchoolSaavyApplication.class, args);
    }
}
