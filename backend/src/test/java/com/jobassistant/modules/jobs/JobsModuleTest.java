package com.jobassistant.modules.jobs;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import com.jobassistant.modules.jobs.api.JobsApi;
import com.jobassistant.shared.error.ModuleNotReadyException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("local")
class JobsModuleTest {
    @Autowired JobsApi api;
    @Test void unfinishedBusinessFailsExplicitly() {
        assertThatThrownBy(() -> api.getTarget("test-id")).isInstanceOf(ModuleNotReadyException.class);
    }
}
