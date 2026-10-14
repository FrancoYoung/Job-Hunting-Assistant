package com.jobassistant.modules.account.security;

import com.jobassistant.modules.account.domain.AccountPrincipal;
import com.jobassistant.modules.account.repository.AccountRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.dao.DataAccessException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.time.Clock;
import java.util.Set;

/** Checks expiry and revocation before every authenticated API request. */
public class AccountSessionFilter extends OncePerRequestFilter {
    private static final Set<String> DIAGNOSTICS = Set.of("/api/health", "/api/account/status", "/api/profile/status",
        "/api/jobs/status", "/api/resume/status", "/api/ai-tools/status", "/api/account/continuation/capabilities");
    private static final Set<String> AUTH_ENTRY = Set.of("/api/account/csrf", "/api/account/login", "/api/account/register");
    private final AccountRepository accounts;
    private final AccountAuthProperties properties;
    private final Clock clock;
    private final AccountSecurityResponses responses;
    public AccountSessionFilter(AccountRepository accounts, AccountAuthProperties properties, Clock clock, AccountSecurityResponses responses) {
        this.accounts = accounts; this.properties = properties; this.clock = clock; this.responses = responses;
    }
    @Override protected boolean shouldNotFilter(HttpServletRequest request) {
        // Logout must revoke both account and guest credentials even for a stale account session.
        // It remains CSRF-protected; no other operation may bypass expiry/status validation.
        return !path(request).startsWith("/api/") || DIAGNOSTICS.contains(path(request))
            || ("POST".equals(request.getMethod()) && "/api/account/logout".equals(path(request)));
    }
    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
        throws ServletException, IOException {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated() || authentication instanceof AnonymousAuthenticationToken) {
            chain.doFilter(request, response); return;
        }
        var session = request.getSession(false);
        String code = null;
        int status = 401;
        if (!(authentication.getPrincipal() instanceof AccountPrincipal principal) || session == null) code = "UNAUTHENTICATED";
        else {
            long now = clock.millis();
            Object started = session.getAttribute(AccountSessionService.STARTED_AT);
            Object last = session.getAttribute(AccountSessionService.LAST_ACTIVITY_AT);
            if (!(started instanceof Long since) || !(last instanceof Long seen)
                || now - since >= properties.getAbsoluteTimeout().toMillis() || now - seen >= properties.getIdleTimeout().toMillis()
                || since > now || seen > now) code = "SESSION_EXPIRED";
            else {
                try {
                    var current = accounts.findById(principal.userId()).orElse(null);
                    if (current == null || "DELETED".equals(current.status())) code = "UNAUTHENTICATED";
                    else if ("DISABLED".equals(current.status())) { code = "ACCOUNT_DISABLED"; status = 403; }
                    else if ("DELETING".equals(current.status())) { code = "ACCOUNT_DELETING"; status = 403; }
                    else if (!"ACTIVE".equals(current.status()) || current.authVersion() != principal.authVersion()
                        || !current.role().equals(principal.role())) code = "SESSION_EXPIRED";
                    else session.setAttribute(AccountSessionService.LAST_ACTIVITY_AT, now);
                } catch (DataAccessException unavailable) {
                    responses.write(response, 503, "ACCOUNT_STORAGE_UNAVAILABLE", "账号服务暂时不可用，请稍后重试", null); return;
                }
            }
        }
        if (code == null) { chain.doFilter(request, response); return; }
        new SecurityContextLogoutHandler().logout(request, response, authentication);
        if (AUTH_ENTRY.contains(path(request))) { chain.doFilter(request, response); return; }
        String message = switch (code) {
            case "ACCOUNT_DISABLED" -> "账号已被禁用，请联系管理员";
            case "ACCOUNT_DELETING" -> "账号处于删除流程";
            default -> "登录已过期，请重新登录";
        };
        responses.write(response, status, code, message, null);
    }
    private static String path(HttpServletRequest request) {
        return request.getServletPath().isEmpty()
            ? request.getRequestURI().substring(request.getContextPath().length()) : request.getServletPath();
    }
}
