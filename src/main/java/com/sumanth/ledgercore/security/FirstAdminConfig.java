package com.sumanth.ledgercore.security;

import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

@Configuration
@Profile("bootstrap-admin")
public class FirstAdminConfig {
    @Bean
    ApplicationRunner createFirstAdmin(JdbcTemplate db, PasswordEncoder encoder) {
        return args -> {
            Integer count = db.queryForObject(
                    "SELECT COUNT(*) FROM app_users WHERE user_role='ADMIN' OR username='admin'", Integer.class);
            if (count != null && count != 0) {
                System.out.println("Admin already present or username reserved. No credentials changed.");
                return;
            }
            String secret = System.getenv("LEDGERCORE_ADMIN_PASSWORD");
            if (secret == null || secret.isBlank() || secret.length() < 15 || secret.length() > 128)
                throw new IllegalStateException("Set LEDGERCORE_ADMIN_PASSWORD to 15-128 characters.");
            db.update("INSERT INTO app_users(username,password_hash,user_role) VALUES(?,?,'ADMIN')",
                    "admin", encoder.encode(secret));
            System.out.println("Created LedgerCore admin. Stop and restart without bootstrap-admin.");
        };
    }
}
