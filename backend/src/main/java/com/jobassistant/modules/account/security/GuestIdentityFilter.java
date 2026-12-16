package com.jobassistant.modules.account.security;

import com.jobassistant.modules.account.domain.GuestPrincipal;
import com.jobassistant.modules.account.service.AccountException;
import com.jobassistant.modules.account.service.GuestIdentityService;
import com.jobassistant.shared.error.ModuleNotReadyException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/** Resolves a guest only for this request, without saving any authentication to HttpSession. */
public class GuestIdentityFilter extends OncePerRequestFilter {
    private static final Set<String> PUBLIC_ENTRY = Set.of("/api/health", "/api/account/status", "/api/profile/status",
        "/api/jobs/status", "/api/jobs/market-home", "/api/resume/status", "/api/ai-tools/status", "/api/account/csrf",
        "/api/account/login", "/api/account/register", "/api/account/logout", "/api/account/continuation/capabilities");
    private final GuestIdentityService identities;
    private final AccountSecurityResponses responses;

    public GuestIdentityFilter(GuestIdentityService identities, AccountSecurityResponses responses) {
        this.identities = identities; this.responses = responses;
    }

    @Override protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getServletPath().isEmpty()
            ? request.getRequestURI().substring(request.getContextPath().length()) : request.getServletPath();
        return !path.startsWith("/api/") || PUBLIC_ENTRY.contains(path);
    }

    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
        throws ServletException, IOException {
        var previous = SecurityContextHolder.getContext();
        var authentication = previous.getAuthentication();
        if (authentication != null && authentication.isAuthenticated()
            && !(authentication instanceof AnonymousAuthenticationToken) && !(authentication.getPrincipal() instanceof GuestPrincipal)) {
            chain.doFilter(request, response); return;
        }
        try {
            var guest = identities.getCurrentGuest(request);
            if (guest.isPresent()) {
                GuestPrincipal principal = GuestPrincipal.from(guest.get());
                var context = SecurityContextHolder.createEmptyContext();
                context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.authorities()));
                SecurityContextHolder.setContext(context);
            } else if (authentication != null && authentication.getPrincipal() instanceof GuestPrincipal) {
                SecurityContextHolder.setContext(SecurityContextHolder.createEmptyContext());
            }
        } catch (AccountException error) {
            responses.write(response, error.status().value(), error.code(), error.getMessage(), null); return;
        } catch (ModuleNotReadyException unavailable) {
            responses.write(response, 501, "NOT_IMPLEMENTED", unavailable.getMessage(), null); return;
        }
        try { chain.doFilter(request, response); }
        finally { SecurityContextHolder.setContext(previous); }
    }
}
