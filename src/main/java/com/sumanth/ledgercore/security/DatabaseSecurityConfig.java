package com.sumanth.ledgercore.security;

import java.util.Locale;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.http.HttpStatus;

@Configuration
public class DatabaseSecurityConfig {
    @Bean
    PasswordEncoder passwordEncoder() {
        return new Pbkdf2PasswordEncoder("", 16, 600_000,
                Pbkdf2PasswordEncoder.SecretKeyFactoryAlgorithm.PBKDF2WithHmacSHA256);
    }

    @Bean
    UserDetailsService databaseUsers(JdbcTemplate db) {
        return input -> db.query("""
                SELECT username, password_hash, user_role, enabled
                FROM app_users WHERE username = ?
                """, (r, i) -> User.withUsername(r.getString("username"))
                    .password(r.getString("password_hash"))
                    .roles(r.getString("user_role"))
                    .disabled(r.getInt("enabled") != 1)
                    .build(), input.strip().toLowerCase(Locale.ROOT))
                .stream().findFirst()
                .orElseThrow(() -> new UsernameNotFoundException("Invalid credentials"));
    }

    @Bean
    SecurityFilterChain ledgerSecurity(HttpSecurity http) throws Exception {
        // Keep Spring's default session fixation protection and CSRF checks.
        http.authorizeHttpRequests(auth -> auth
                .requestMatchers("/", "/login", "/error", "/brand.css", "/atrium.svg", "/mark.svg").permitAll()
                .anyRequest().authenticated())
            .exceptionHandling(errors -> errors.defaultAuthenticationEntryPointFor(
                new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED),
                PathPatternRequestMatcher.withDefaults().matcher("/api/**")))
            .formLogin(form -> form.loginPage("/login").defaultSuccessUrl("/index.html", true).permitAll())
            .logout(logout -> logout.logoutSuccessUrl("/login?logout")
                .invalidateHttpSession(true).deleteCookies("JSESSIONID"));
        return http.build();
    }
}
