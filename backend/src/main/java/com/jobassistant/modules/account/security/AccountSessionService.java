package com.jobassistant.modules.account.security;

import com.jobassistant.modules.account.domain.AccountPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.CookieClearingLogoutHandler;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.csrf.CsrfLogoutHandler;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.stereotype.Service;
import java.time.Clock;

@Service
public class AccountSessionService {
    public static final String STARTED_AT = "ACCOUNT_AUTH_STARTED_AT";
    public static final String LAST_ACTIVITY_AT = "ACCOUNT_AUTH_LAST_ACTIVITY_AT";
    private final HttpSessionSecurityContextRepository contexts;
    private final HttpSessionCsrfTokenRepository csrf;
    private final AccountAuthProperties properties;
    private final Clock clock;
    public AccountSessionService(HttpSessionSecurityContextRepository contexts, HttpSessionCsrfTokenRepository csrf,
                                 AccountAuthProperties properties, Clock clock) {
        this.contexts = contexts; this.csrf = csrf; this.properties = properties; this.clock = clock;
    }
    public void establish(AccountPrincipal principal, HttpServletRequest request, HttpServletResponse response) {
        var authentication = UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.authorities());
        var session = request.getSession(true);
        new ChangeSessionIdAuthenticationStrategy().onAuthentication(authentication, request, response);
        new CsrfAuthenticationStrategy(csrf).onAuthentication(authentication, request, response);
        session.setMaxInactiveInterval(Math.toIntExact(properties.getIdleTimeout().toSeconds()));
        session.setAttribute(STARTED_AT, clock.millis());
        session.setAttribute(LAST_ACTIVITY_AT, clock.millis());
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        contexts.saveContext(context, request, response);
    }
    public void logout(HttpServletRequest request, HttpServletResponse response) {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        new CsrfLogoutHandler(csrf).logout(request, response, authentication);
        var handler = new SecurityContextLogoutHandler();
        handler.setSecurityContextRepository(contexts);
        handler.logout(request, response, authentication);
        new CookieClearingLogoutHandler("JSESSIONID").logout(request, response, authentication);
    }
}
