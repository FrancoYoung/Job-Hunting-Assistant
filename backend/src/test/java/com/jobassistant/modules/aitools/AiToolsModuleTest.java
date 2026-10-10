package com.jobassistant.modules.aitools;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import com.jobassistant.modules.aitools.api.AiToolsApi;
import com.jobassistant.shared.error.ModuleNotReadyException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("local")
class AiToolsModuleTest {
    @Autowired AiToolsApi api;
    @Test void unfinishedBusinessFailsExplicitly() {
        assertThatThrownBy(() -> api.getProposal("test-id")).isInstanceOf(ModuleNotReadyException.class);
    }
}
