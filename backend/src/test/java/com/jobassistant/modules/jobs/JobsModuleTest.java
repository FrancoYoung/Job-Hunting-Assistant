package com.jobassistant.modules.jobs;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import com.jobassistant.modules.jobs.api.JobsApi;
import com.jobassistant.modules.jobs.service.JobsException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("local")
class JobsModuleTest {
    @Autowired JobsApi api;
    @Test void missingTargetIsNotFabricated() {
        assertThatThrownBy(() -> api.getTarget("test-id")).isInstanceOf(JobsException.class)
                .hasMessage("记录不存在或不可访问");
    }
}
