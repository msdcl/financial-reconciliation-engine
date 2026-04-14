package com.reconciliation.engine.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Seeds a default {@code demo / demo123} user on boot so the UI has something to log into
 * without a separate signup flow. Idempotent: a re-run just skips if the user already exists.
 */
@Configuration
public class UserSeeder {

    private static final Logger log = LoggerFactory.getLogger(UserSeeder.class);

    @Bean
    ApplicationRunner seedDemoUser(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        return args -> {
            if (userRepository.findByUsername("demo").isPresent()) {
                return;
            }
            userRepository.insert("demo", "Demo User", passwordEncoder.encode("demo123"));
            log.info("Seeded default user: demo / demo123");
        };
    }
}
