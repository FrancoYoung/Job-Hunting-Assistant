package com.jobassistant.modules.account.api;

/** Public cross-module contract. Owner A. */
public record CurrentUser(String userId, String username, String role) {

}
