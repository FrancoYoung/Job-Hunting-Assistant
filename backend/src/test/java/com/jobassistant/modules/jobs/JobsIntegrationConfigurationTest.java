package com.jobassistant.modules.jobs;

import com.jobassistant.modules.jobs.integration.*;
import com.jobassistant.modules.jobs.service.JobsException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.json.JsonMapper;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;

class JobsIntegrationConfigurationTest {
    @Test void missingCredentialsAndSourceFailWithoutNetworkOrFakeData() {
        var env = new MockEnvironment(); var mapper = JsonMapper.builder().build();
        var ai = new JobsAiClient(env, mapper); var source = new JsonRecruitmentSource(env, mapper);
        assertThat(ai.configured()).isFalse(); assertThat(source.configured()).isFalse();
        assertThatThrownBy(() -> ai.extract("extract", Map.of())).isInstanceOfSatisfying(JobsException.class,
                e -> assertThat(e.code()).isEqualTo("JOBS_AI_NOT_CONFIGURED"));
        assertThatThrownBy(source::fetch).isInstanceOfSatisfying(JobsException.class,
                e -> assertThat(e.code()).isEqualTo("JOBS_SOURCE_NOT_CONFIGURED"));
    }
    @Test void unsupportedTransportIsRejectedWithoutLeakingConfiguredKey() {
        var env = new MockEnvironment().withProperty("JOBS_AI_ENDPOINT", "http://example.com/chat")
                .withProperty("JOBS_AI_MODEL", "example").withProperty("JOBS_AI_KEY", "private-test-value")
                .withProperty("JOBS_RECRUITMENT_SOURCE", "example").withProperty("JOBS_RECRUITMENT_ENDPOINT", "file:///etc/passwd");
        var mapper = JsonMapper.builder().build();
        assertThatThrownBy(() -> new JobsAiClient(env, mapper).extract("extract", Map.of()))
                .isInstanceOf(JobsException.class).hasMessageNotContaining("private-test-value");
        assertThatThrownBy(() -> new JsonRecruitmentSource(env, mapper).fetch()).isInstanceOf(JobsException.class);
    }
    @Test void fallsBackToDeepSeekKeyWhenJobsSpecificVarsAreAbsent() {
        var env = new MockEnvironment().withProperty("DEEPSEEK_API_KEY", "test-deepseek-key")
                .withProperty("DEEPSEEK_MODEL", "deepseek-chat");
        var ai = new JobsAiClient(env, JsonMapper.builder().build());
        assertThat(ai.configured()).isTrue();
        assertThat(ai.version()).isEqualTo("jobs-extraction-v1/deepseek-chat");
    }
}
