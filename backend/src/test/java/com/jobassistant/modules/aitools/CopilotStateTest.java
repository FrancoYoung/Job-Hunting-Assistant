package com.jobassistant.modules.aitools;

import com.jobassistant.modules.aitools.domain.CopilotState.*;
import java.time.Duration;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class CopilotStateTest {
    @Test void snapshotsAndRevisionMetadataRoundTripWithoutLeakingVersionIntoPayload() {
        var mapper = new ObjectMapper();
        var s = new Session("alice", "LOCAL_USER_SUPPLIED", CopilotWorkflowTest.base(), CopilotWorkflowTest.facts(), Duration.ofDays(30));
        s.revision = 12;
        String json = mapper.writeValueAsString(s);
        var restored = mapper.readValue(json, Session.class);
        assertThat(restored.base).isEqualTo(s.base);
        assertThat(restored.facts).isEqualTo(s.facts);
        assertThat(restored.createdAt).isEqualTo(s.createdAt);
        assertThat(restored.revision).isZero();
        assertThat(json).doesNotContain("\"revision\":12");
    }
}
