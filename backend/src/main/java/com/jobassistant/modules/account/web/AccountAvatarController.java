package com.jobassistant.modules.account.web;

import com.jobassistant.modules.account.service.AccountAvatarService;
import com.jobassistant.shared.api.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.io.IOException;

@RestController
@RequestMapping("/api/account/avatar")
public class AccountAvatarController {
    private final AccountAvatarService avatars;
    public AccountAvatarController(AccountAvatarService avatars) { this.avatars = avatars; }
    @GetMapping public ResponseEntity<ApiResponse<AccountAvatarService.Avatar>> read() { return response(avatars.read()); }
    @PutMapping public ResponseEntity<ApiResponse<AccountAvatarService.Avatar>> upload(HttpServletRequest request) throws IOException {
        return response(avatars.upload(request.getInputStream().readNBytes(AccountAvatarService.MAX_BYTES + 1)));
    }
    @DeleteMapping public ResponseEntity<ApiResponse<AccountAvatarService.Avatar>> clear() { return response(avatars.clear()); }
    private ResponseEntity<ApiResponse<AccountAvatarService.Avatar>> response(AccountAvatarService.Avatar avatar) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.ok(avatar));
    }
}
