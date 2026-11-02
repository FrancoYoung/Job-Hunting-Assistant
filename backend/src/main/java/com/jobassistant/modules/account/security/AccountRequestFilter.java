package com.jobassistant.modules.account.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.Clock;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Bounds credential request bodies and expensive password verification work. */
public class AccountRequestFilter extends OncePerRequestFilter {
    private final AccountAuthProperties properties;
    private final Clock clock;
    private final AccountSecurityResponses responses;
    private final ObjectMapper mapper;
    private final Map<String, Window> windows = new HashMap<>();
    public AccountRequestFilter(AccountAuthProperties properties, Clock clock, AccountSecurityResponses responses, ObjectMapper mapper) {
        this.properties = properties; this.clock = clock; this.responses = responses; this.mapper = mapper;
    }
    @Override protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getServletPath().isEmpty()
            ? request.getRequestURI().substring(request.getContextPath().length()) : request.getServletPath();
        return !"POST".equals(request.getMethod()) || !("/api/account/login".equals(path)
            || "/api/account/register".equals(path) || "/api/account/password".equals(path));
    }
    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
        throws ServletException, IOException {
        if (!consume("source:" + request.getRemoteAddr(), properties.getMaxAttemptsPerMinute())) { limited(response); return; }
        byte[] body = request.getInputStream().readNBytes(4097);
        if (body.length > 4096) { responses.write(response, 413, "REQUEST_TOO_LARGE", "账号请求内容过大", null); return; }
        String identity = "invalid";
        try {
            var json = mapper.readTree(body);
            if (json != null && json.has("username") && json.get("username").isString()) {
                String value = json.get("username").asString().strip().toLowerCase(Locale.ROOT);
                if (value.matches("[a-z0-9_]{4,32}")) identity = value;
            }
        } catch (RuntimeException malformed) { /* Scoped account advice reports a safe validation error. */ }
        if (!consume("identity:" + request.getRemoteAddr() + ":" + identity, properties.getMaxAttemptsPerIdentity())) {
            limited(response); return;
        }
        chain.doFilter(new BufferedRequest(request, body), response);
    }
    private synchronized boolean consume(String key, int maximum) {
        long minute = clock.millis() / 60000;
        windows.entrySet().removeIf(entry -> entry.getValue().minute != minute);
        Window window = windows.get(key);
        if (window == null && windows.size() >= 10000) return false;
        if (window == null) { window = new Window(minute); windows.put(key, window); }
        return ++window.attempts <= maximum;
    }
    private void limited(HttpServletResponse response) throws IOException {
        long seconds = 60 - (clock.millis() / 1000 % 60);
        response.setHeader("Retry-After", Long.toString(seconds));
        responses.write(response, 429, "RATE_LIMITED", "操作过于频繁，请稍后重试", Map.of("retryAfterSeconds", seconds));
    }
    private static final class Window {
        final long minute;
        int attempts;
        Window(long minute) { this.minute = minute; }
    }
    private static final class BufferedRequest extends HttpServletRequestWrapper {
        private final byte[] body;
        BufferedRequest(HttpServletRequest request, byte[] body) { super(request); this.body = body; }
        @Override public ServletInputStream getInputStream() {
            ByteArrayInputStream input = new ByteArrayInputStream(body);
            return new ServletInputStream() {
                @Override public int read() { return input.read(); }
                @Override public boolean isFinished() { return input.available() == 0; }
                @Override public boolean isReady() { return true; }
                @Override public void setReadListener(ReadListener listener) { throw new UnsupportedOperationException("Synchronous account input only"); }
            };
        }
    }
}
