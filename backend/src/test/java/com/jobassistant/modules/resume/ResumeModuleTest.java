package com.jobassistant.modules.resume;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import com.jobassistant.modules.resume.api.ResumeApi;
import com.jobassistant.modules.resume.service.ResumeException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("local")
class ResumeModuleTest {
    @Autowired ResumeApi api;
    @Test void anonymousReadNeverReturnsFabricatedResume() {
        assertThatThrownBy(() -> api.getSnapshot("test-id", "test-id")).isInstanceOfAny(ResumeException.class, com.jobassistant.shared.error.ModuleNotReadyException.class);
    }
}
