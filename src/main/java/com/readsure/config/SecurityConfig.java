package com.readsure.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Browser users sign in with a form; API clients can use HTTP Basic.
 * Roles: VIEWER (read and ask only), REVIEWER (also upload, decide, GST match, evaluation), ADMIN (everything).
 * Demo passwords come from configuration and can be overridden with environment variables.
 */
@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/login", "/css/**", "/js/**", "/img/**", "/favicon.ico", "/manifest.webmanifest", "/error", "/actuator/health").permitAll()
                        .requestMatchers(HttpMethod.POST, "/documents/*/approve", "/documents/*/reject", "/documents/*/delete").hasAnyRole("REVIEWER", "ADMIN")
                        .requestMatchers(HttpMethod.POST, "/upload", "/samples/load", "/api/documents").hasAnyRole("REVIEWER", "ADMIN")
                        .requestMatchers(HttpMethod.POST, "/gst/**").hasAnyRole("REVIEWER", "ADMIN")
                        .requestMatchers("/eval", "/api/eval").hasAnyRole("REVIEWER", "ADMIN")
                        .anyRequest().authenticated())
                .formLogin(f -> f.loginPage("/login").defaultSuccessUrl("/", true).permitAll())
                .logout(l -> l.logoutSuccessUrl("/login?logout"))
                .httpBasic(Customizer.withDefaults())
                .csrf(c -> c.ignoringRequestMatchers("/api/**"));
        return http.build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    UserDetailsService users(PasswordEncoder encoder,
                             @Value("${readsure.users.demo-password}") String demo,
                             @Value("${readsure.users.viewer-password}") String viewer,
                             @Value("${readsure.users.admin-password}") String admin) {
        return new InMemoryUserDetailsManager(
                User.withUsername("demo").password(encoder.encode(demo)).roles("REVIEWER").build(),
                User.withUsername("viewer").password(encoder.encode(viewer)).roles("VIEWER").build(),
                User.withUsername("admin").password(encoder.encode(admin.isBlank() ? java.util.UUID.randomUUID().toString() : admin)).roles("ADMIN").build());
    }
}
