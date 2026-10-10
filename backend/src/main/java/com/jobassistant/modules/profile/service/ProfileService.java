package com.jobassistant.modules.profile.service;

import org.springframework.stereotype.Service;
import com.jobassistant.modules.profile.api.ProfileApi;
import com.jobassistant.modules.profile.api.ProfileSnapshot;
import com.jobassistant.shared.error.ModuleNotReadyException;

/** Owner B: 已确认事实及档案快照. Business implementation pending. */
@Service
public class ProfileService implements ProfileApi {
    @Override
    public ProfileSnapshot getConfirmedSnapshot(String userId) {
        throw new ModuleNotReadyException("profile");
    }
}
