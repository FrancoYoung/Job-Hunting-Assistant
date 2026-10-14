package com.jobassistant.modules.account.api;

import java.util.List;

public record AdminUserPage(List<AdminUserSummary> items, int page, int size, long total) {
    public AdminUserPage {
        items = List.copyOf(items);
    }
}
