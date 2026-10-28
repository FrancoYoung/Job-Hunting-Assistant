package com.jobassistant.modules.profile;

import com.jobassistant.modules.profile.api.ProfileDocument;
import com.jobassistant.modules.profile.repository.JdbcProfileRepository;
import com.jobassistant.modules.profile.service.ProfileException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** SQL contract tests. Actual MySQL/Flyway integration is recorded separately as pending. */
class JdbcProfileRepositoryTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final JsonMapper json = JsonMapper.builder().build();
    private final JdbcProfileRepository repository = new JdbcProfileRepository(jdbc, json);
    private ProfileDocument saved(long revision) {
        var draft = ProfileServiceTest.complete();
        return new ProfileDocument("server-generated-id", revision, draft.basics(), draft.experiences(), draft.preferences(), draft.migrationKeys());
    }
    @Test void persistedJsonRoundTripPreservesFactsNullsAndSources() {
        var document = saved(1);
        assertThat(json.readValue(json.writeValueAsString(document), ProfileDocument.class)).isEqualTo(document);
    }
    @Test void failedCompareAndSwapDoesNotInsertHistory() {
        when(jdbc.update(startsWith("UPDATE profile_document"), any(Object[].class))).thenReturn(0);
        assertThatThrownBy(() -> repository.save("account-a", 1, saved(2))).isInstanceOf(ProfileException.class);
        verify(jdbc, never()).update(startsWith("INSERT INTO profile_document_history"), any(Object[].class));
    }
    @Test void competingFirstInsertIsReportedAsAConflict() {
        when(jdbc.update(startsWith("INSERT INTO profile_document ("), any(Object[].class)))
            .thenThrow(new DuplicateKeyException("competing first write"));
        assertThatThrownBy(() -> repository.save("account-a", 0, saved(1))).isInstanceOf(ProfileException.class);
    }
    @Test void compareAndSwapIncludesOwnerProfileAndRevisionBeforeAddingHistory() {
        var document = saved(2);
        String payload = json.writeValueAsString(document);
        when(jdbc.update("UPDATE profile_document SET revision = ?, payload = ? WHERE owner_id = ? AND profile_id = ? AND revision = ?",
            2L, payload, "account-a", document.profileId(), 1L)).thenReturn(1);
        assertThat(repository.save("account-a", 1, document)).isEqualTo(document);
        verify(jdbc).update("INSERT INTO profile_document_history (owner_id, revision, payload) VALUES (?, ?, ?)", "account-a", 2L, payload);
    }
    @Test void accountCleanupScopesBothTablesToTheAuthenticatedOwner() {
        repository.delete("account-a");
        verify(jdbc).update("DELETE FROM profile_document_history WHERE owner_id = ?", "account-a");
        verify(jdbc).update("DELETE FROM profile_document WHERE owner_id = ?", "account-a");
    }
}
