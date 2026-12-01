package com.schoolsaavy;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * SchoolSaavy API — Spring Boot migration of the Laravel 12 backend.
 *
 * <p>See {@code docs/MIGRATION-ANALYSIS.md} for the source-system inventory and
 * {@code docs/DECISIONS.md} for every intentional deviation from PHP behaviour.
 */
// Authentication is handled entirely by SanctumAuthenticationFilter; no
// UserDetailsService exists. Left to its own devices Boot registers an
// inMemoryUserDetailsManager with a random password and logs it on every
// start, which is noise at best and an unused credential path at worst.
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
@ConfigurationPropertiesScan
@EnableScheduling
@EnableAsync
public class SchoolSaavyApplication {

    public static void main(String[] args) {
        SpringApplication.run(SchoolSaavyApplication.class, args);
    }
}
