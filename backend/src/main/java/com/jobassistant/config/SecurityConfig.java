package com.jobassistant.config;

import com.jobassistant.modules.account.domain.AccountPrincipal;
import com.jobassistant.modules.account.repository.AccountRepository;
import com.jobassistant.modules.account.security.*;
import com.jobassistant.modules.account.service.AuthenticationService;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.security.authentication.AuthenticationManager;
import com.jobassistant.modules.account.service.AccountException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.core.context.SecurityContextHolder;
import com.jobassistant.modules.account.domain.GuestPrincipal;
import com.jobassistant.modules.account.service.GuestIdentityService;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.csrf.*;
import tools.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.util.Map;

@Configuration
@EnableMethodSecurity
@EnableScheduling
@EnableConfigurationProperties(AccountAuthProperties.class)
public class SecurityConfig {
    @Bean Clock accountClock() { return Clock.systemUTC(); }
    @Bean PasswordEncoder passwordEncoder() {
        return new DelegatingPasswordEncoder("argon2", Map.of("argon2", new Argon2PasswordEncoder(16, 32, 1, 19456, 2)));
    }
    @Bean HttpSessionSecurityContextRepository accountSecurityContextRepository() {
        var repository = new HttpSessionSecurityContextRepository();
        repository.setDisableUrlRewriting(true);
        return repository;
    }
    @Bean HttpSessionCsrfTokenRepository accountCsrfRepository() { return new HttpSessionCsrfTokenRepository(); }
    @Bean AccountSecurityResponses accountSecurityResponses(ObjectMapper mapper) { return new AccountSecurityResponses(mapper); }
    @Bean AuthenticationManager authenticationManager(AuthenticationService service) {
        return authentication -> {
            if (!(authentication instanceof UsernamePasswordAuthenticationToken)
                || !(authentication.getCredentials() instanceof String password)) throw AccountException.invalidCredentials();
            AccountPrincipal principal = service.authenticate(authentication.getName(), password);
            return UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.authorities());
        };
    }
    @Bean
    @Profile("!account-admin-bootstrap")
    SecurityFilterChain security(HttpSecurity http, HttpSessionSecurityContextRepository contexts,
        HttpSessionCsrfTokenRepository csrf, AuthenticationManager manager, AccountRepository accounts,
        AccountAuthProperties properties, Clock clock, AccountSecurityResponses responses, ObjectMapper mapper,
        GuestIdentityService guests) throws Exception {
        http.securityContext(context -> context.securityContextRepository(contexts).requireExplicitSave(true))
            .authenticationManager(manager).csrf(config -> config.csrfTokenRepository(csrf))
            .requestCache(AbstractHttpConfigurer::disable)
            .authorizeHttpRequests(auth -> auth.requestMatchers(
                "/api/health", "/api/account/status", "/api/profile/status", "/api/jobs/status",
                "/api/resume/status", "/api/ai-tools/status", "/api/account/me", "/api/account/csrf",
                "/api/account/continuation/capabilities"
            ).permitAll().requestMatchers(org.springframework.http.HttpMethod.POST,
                "/api/account/register", "/api/account/login", "/api/account/logout", "/api/account/guest-session"
            ).permitAll()
            .requestMatchers(org.springframework.http.HttpMethod.GET, "/api/jobs/market-home").permitAll()
            .requestMatchers(org.springframework.http.HttpMethod.POST, "/api/account/password").hasAnyRole("STUDENT", "ADMIN")
            .requestMatchers("/api/account/avatar").hasAnyRole("STUDENT", "ADMIN")
            .requestMatchers("/api/account/applications", "/api/account/applications/*").hasAnyRole("STUDENT", "ADMIN")
            .requestMatchers("/api/account/flow-intents/*/claim", "/api/account/flow-intents/*/target-continuation",
                "/api/account/flow-intents/*/target", "/api/account/transfers/**").hasAnyRole("STUDENT", "ADMIN")
            .requestMatchers("/api/account/flow-intents", "/api/account/flow-intents/*").hasAnyRole("GUEST", "STUDENT", "ADMIN")
            .requestMatchers("/api/admin/**", "/api/jobs/admin/**", "/api/profile/admin/**").hasRole("ADMIN")
            // A supplies coarse boundaries. Each data module must also verify its resource owner.
            .requestMatchers("/api/profile/**", "/api/jobs/**").hasAnyRole("GUEST", "STUDENT", "ADMIN")
            // Preserve denial for legacy singular /photo/** path; active photo endpoints live under /photos/**.
            .requestMatchers("/api/ai-tools/photo/**").denyAll()
            .requestMatchers("/api/ai-tools/photos/**").hasAnyRole("STUDENT", "ADMIN")
            .requestMatchers("/api/resume/**", "/api/ai-tools/**").hasAnyRole("STUDENT", "ADMIN")
            .anyRequest().denyAll())
            .formLogin(AbstractHttpConfigurer::disable).httpBasic(AbstractHttpConfigurer::disable).logout(AbstractHttpConfigurer::disable)
            .exceptionHandling(errors -> errors
                .authenticationEntryPoint((req, res, e) -> responses.write(res, 401, "UNAUTHENTICATED", "请登录后继续", null))
                .accessDeniedHandler((req, res, e) -> {
                    boolean invalidCsrf = e instanceof InvalidCsrfTokenException || e instanceof MissingCsrfTokenException;
                    var current = SecurityContextHolder.getContext().getAuthentication();
                    boolean guestNeedsLogin = !invalidCsrf && current != null && current.getPrincipal() instanceof GuestPrincipal;
                    responses.write(res, guestNeedsLogin ? 401 : 403,
                        invalidCsrf ? "CSRF_INVALID" : guestNeedsLogin ? "UNAUTHENTICATED" : "FORBIDDEN",
                        invalidCsrf ? "安全令牌已失效，请重试" : guestNeedsLogin ? "请登录后继续" : "当前账号无权执行此操作", null);
                }))
            // These filters belong only to the security chain, not the servlet container.
            .addFilterAfter(new AccountSessionFilter(accounts, properties, clock, responses), SecurityContextHolderFilter.class)
            .addFilterAfter(new GuestIdentityFilter(guests, responses), AccountSessionFilter.class)
            .addFilterBefore(new AccountRequestFilter(properties, clock, responses, mapper), CsrfFilter.class);
        return http.build();
    }
}
