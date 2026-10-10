package com.jobassistant.modules.account;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import com.jobassistant.modules.account.api.AccountApi;
import com.jobassistant.shared.error.ModuleNotReadyException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("local")
class AccountModuleTest {
    @Autowired AccountApi api;
    @Test void unfinishedBusinessFailsExplicitly() {
        assertThatThrownBy(() -> api.currentUser()).isInstanceOf(ModuleNotReadyException.class);
    }
}
