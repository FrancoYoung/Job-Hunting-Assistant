package com.jobassistant.modules.account.service;

import org.springframework.stereotype.Service;
import com.jobassistant.modules.account.api.AccountApi;
import com.jobassistant.modules.account.api.CurrentUser;
import com.jobassistant.shared.error.ModuleNotReadyException;

/** Owner A: 身份查询与登录业务. Business implementation pending. */
@Service
public class AccountService implements AccountApi {
    @Override
    public CurrentUser currentUser() {
        throw new ModuleNotReadyException("account");
    }
}
