package com.jobassistant.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

@Configuration
public class SecurityConfig {
    @Bean
    SecurityFilterChain security(HttpSecurity http) throws Exception {
        // Only scaffold diagnostics are public. A adds reviewed business rules when authentication exists.
        http.authorizeHttpRequests(auth -> auth.requestMatchers(
            "/api/health", "/api/account/status", "/api/profile/status", "/api/jobs/status", "/api/resume/status", "/api/ai-tools/status"
        ).permitAll().anyRequest().denyAll())
        .formLogin(AbstractHttpConfigurer::disable).httpBasic(AbstractHttpConfigurer::disable)
        .exceptionHandling(errors -> errors
            .authenticationEntryPoint((req, res, e) -> {
                res.setStatus(401); res.setContentType("application/json;charset=UTF-8");
                res.getWriter().write("{\"code\":\"UNAUTHENTICATED\",\"message\":\"Authentication is not configured yet\",\"data\":null}");
            })
            .accessDeniedHandler((req, res, e) -> {
                res.setStatus(403); res.setContentType("application/json;charset=UTF-8");
                res.getWriter().write("{\"code\":\"FORBIDDEN\",\"message\":\"Access denied\",\"data\":null}");
            }));
        return http.build();
    }
    @Bean
    UserDetailsService users() {
        // Prevent Spring Boot's generated demo account; A implements real authentication later.
        return username -> { throw new UsernameNotFoundException("No account provider implemented"); };
    }
}
