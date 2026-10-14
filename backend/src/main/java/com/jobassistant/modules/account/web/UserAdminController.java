package com.jobassistant.modules.account.web;

import com.jobassistant.modules.account.api.AdminUserPage;
import com.jobassistant.modules.account.api.AdminUserSummary;
import com.jobassistant.modules.account.service.UserAdminService;
import com.jobassistant.shared.api.ApiResponse;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/users")
public class UserAdminController {
    private final UserAdminService administration;
    public UserAdminController(UserAdminService administration) { this.administration = administration; }

    @GetMapping
    public ApiResponse<AdminUserPage> users(
        @RequestParam(defaultValue = "") String query,
        @RequestParam(defaultValue = "") String status,
        @RequestParam(defaultValue = "1") int page,
        @RequestParam(defaultValue = "20") int size
    ) {
        return new ApiResponse<>("OK", "账号列表查询成功", administration.list(query, status, page, size));
    }

    @PatchMapping("/{userId}/status")
    public ApiResponse<AdminUserSummary> status(@PathVariable String userId, @RequestBody UserStatusRequest input) {
        return new ApiResponse<>("OK", "账号状态已更新",
            administration.changeStatus(userId, input.getStatus(), input.getExpectedVersion()));
    }
}
