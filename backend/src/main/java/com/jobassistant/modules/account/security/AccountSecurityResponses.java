package com.jobassistant.modules.account.security;

import com.jobassistant.shared.api.ApiResponse;
import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.ObjectMapper;
import java.io.IOException;

public class AccountSecurityResponses {
    private final ObjectMapper mapper;
    public AccountSecurityResponses(ObjectMapper mapper) { this.mapper = mapper; }
    public void write(HttpServletResponse response, int status, String code, String message, Object data) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        response.setHeader("Cache-Control", "no-store");
        mapper.writeValue(response.getWriter(), new ApiResponse<>(code, message, data));
    }
}
