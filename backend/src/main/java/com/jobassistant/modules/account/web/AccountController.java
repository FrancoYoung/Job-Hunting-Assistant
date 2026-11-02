package com.jobassistant.modules.account.web;

import com.jobassistant.shared.api.ApiResponse;
import com.jobassistant.shared.api.ModuleStatus;
import com.jobassistant.modules.account.api.CurrentUser;
import com.jobassistant.modules.account.domain.AccountPrincipal;
import com.jobassistant.modules.account.security.AccountSessionService;
import com.jobassistant.modules.account.service.AccountService;
import com.jobassistant.modules.account.service.AuthenticationService;
import com.jobassistant.modules.account.service.GuestIdentityService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.List;

@RestController
@RequestMapping("/api/account")
public class AccountController {
    private final AuthenticationService authentication;
    private final AuthenticationManager authenticationManager;
    private final AccountService accounts;
    private final AccountSessionService sessions;
    private final GuestIdentityService guests;

    public AccountController(AuthenticationService authentication, AuthenticationManager authenticationManager,
        AccountService accounts, AccountSessionService sessions, GuestIdentityService guests) {
        this.authentication = authentication;
        this.authenticationManager = authenticationManager;
        this.accounts = accounts;
        this.sessions = sessions;
        this.guests = guests;
    }

    @GetMapping("/status")
    public ApiResponse<ModuleStatus> status() {
        return ApiResponse.ok(new ModuleStatus("account", "A", "SCAFFOLD", List.of("AccountService", "GuestTransferService", "UserAdminService")));
    }

    @GetMapping("/csrf")
    public ApiResponse<CsrfResponse> csrf(CsrfToken token) {
        return new ApiResponse<>("OK", "令牌获取成功", new CsrfResponse(token.getToken(), token.getHeaderName()));
    }

    @GetMapping("/me")
    public ApiResponse<IdentityResponse> me(HttpServletRequest request) {
        CurrentUser user = accounts.currentUserOptional().orElse(null);
        boolean guestAvailable = guests.getCurrentGuest(request).isPresent();
        return new ApiResponse<>("OK", "身份查询成功", new IdentityResponse(
            user != null ? "USER" : guestAvailable ? "GUEST" : "ANONYMOUS", user, guestAvailable));
    }

    @PostMapping("/guest-session")
    public ApiResponse<GuestSessionResponse> guestSession(@RequestBody EmptyAccountRequest input,
        HttpServletRequest request, HttpServletResponse response) {
        var guest = guests.ensureGuest(request, response);
        return new ApiResponse<>("OK", "游客身份已准备", new GuestSessionResponse(true, guest.expiresAt()));
    }

    @PostMapping("/register")
    public ResponseEntity<ApiResponse<AuthenticationResponse>> register(
        @RequestBody CredentialsRequest input, HttpServletRequest request, HttpServletResponse response
    ) {
        AccountPrincipal principal = authentication.register(input.getUsername(), input.getPassword());
        try {
            sessions.establish(principal, request, response);
        } catch (RuntimeException sessionFailure) {
            // The account has already committed. Do not encourage a second registration.
            sessions.logout(request, response);
            return ResponseEntity.status(HttpStatus.CREATED).body(new ApiResponse<>(
                "OK", "账号已创建，请登录后继续", new AuthenticationResponse(principal.currentUser(), false)
            ));
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(new ApiResponse<>(
            "OK", "注册成功", new AuthenticationResponse(principal.currentUser(), true)
        ));
    }

    @PostMapping("/login")
    public ApiResponse<AuthenticationResponse> login(
        @RequestBody CredentialsRequest input, HttpServletRequest request, HttpServletResponse response
    ) {
        AccountPrincipal principal = (AccountPrincipal) authenticationManager.authenticate(
            UsernamePasswordAuthenticationToken.unauthenticated(input.getUsername(), input.getPassword())
        ).getPrincipal();
        sessions.establish(principal, request, response);
        return new ApiResponse<>("OK", "登录成功", new AuthenticationResponse(principal.currentUser(), true));
    }

    @PostMapping("/logout")
    public ApiResponse<LogoutResponse> logout(
        @RequestBody(required = false) EmptyAccountRequest input, HttpServletRequest request, HttpServletResponse response
    ) {
        try {
            guests.revokeCurrentGuest(request, response);
        } finally {
            // Even a guest-storage outage must not keep the user's login session alive.
            sessions.logout(request, response);
        }
        return new ApiResponse<>("OK", "已退出登录", new LogoutResponse(true));
    }

    @PostMapping("/password")
    public ApiResponse<PasswordChangeResponse> password(@RequestBody PasswordChangeRequest input,
        HttpServletRequest request, HttpServletResponse response) {
        authentication.changePassword(input.getCurrentPassword(), input.getNewPassword());
        sessions.logout(request, response);
        return new ApiResponse<>("OK", "密码已修改，请重新登录", new PasswordChangeResponse(true, true));
    }

    public record PasswordChangeResponse(boolean changed, boolean reauthenticationRequired) { }

    public record CsrfResponse(String token, String headerName) { }
    public record IdentityResponse(String kind, CurrentUser user, boolean guestAvailable) { }
    public record AuthenticationResponse(CurrentUser user, boolean authenticated) { }
    public record LogoutResponse(boolean loggedOut) { }
    public record GuestSessionResponse(boolean guestAvailable, java.time.Instant expiresAt) { }
}
