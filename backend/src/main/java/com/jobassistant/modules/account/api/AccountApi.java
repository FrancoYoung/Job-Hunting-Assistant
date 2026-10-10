package com.jobassistant.modules.account.api;

/** Owner A. Consumers depend on this interface, never internal services. */
public interface AccountApi {
    CurrentUser currentUser();
}
