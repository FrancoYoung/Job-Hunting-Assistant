package com.jobassistant.modules.profile;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import com.jobassistant.modules.profile.api.ProfileApi;
import com.jobassistant.shared.error.ModuleNotReadyException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("local")
class ProfileModuleTest {
    @Autowired ProfileApi api;
    @Test void missingAccountIdentityNeverFallsBackToAFrontendUserId() {
        assertThatThrownBy(() -> api.getConfirmedSnapshot("test-id")).isInstanceOf(ModuleNotReadyException.class);
    }
}
