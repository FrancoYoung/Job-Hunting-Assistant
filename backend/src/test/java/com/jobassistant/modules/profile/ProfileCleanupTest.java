package com.jobassistant.modules.profile;

import com.jobassistant.modules.account.api.CurrentUser;
import com.jobassistant.modules.profile.api.PdfOriginal;
import com.jobassistant.modules.profile.service.ProfileCleanupService;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import static org.assertj.core.api.Assertions.*;

class ProfileCleanupTest {
    @Test void neitherAUserNorAnAdministratorCanBypassTheDeletionGrant() {
        var documents = new ProfileServiceTest.MemoryRepository();
        var originals = new PdfOriginalServiceTest.MemoryOriginals();
        documents.save("user-a", 0, ProfileServiceTest.complete());
        originals.store("user-a", new PdfOriginal("file-a", "fictional.pdf", 3, 1, Instant.now()), new byte[] {1, 2, 3});
        var ordinary = new ProfileCleanupService(ProfileTestAccounts.user(() -> new CurrentUser("user-b", "test", "USER")), documents, originals, ProfileTestAccounts.WRITABLE);
        assertThatThrownBy(() -> ordinary.cleanupForAccountDeletion("user-a")).hasMessageContaining("无权");
        assertThat(documents.find("user-a")).isPresent();
        var administrator = new ProfileCleanupService(ProfileTestAccounts.user(() -> new CurrentUser("admin", "test", "ADMIN")), documents, originals, ProfileTestAccounts.WRITABLE);
        assertThatThrownBy(() -> administrator.cleanupForAccountDeletion("user-a")).hasMessageContaining("无权");
        var self = new ProfileCleanupService(ProfileTestAccounts.user(() -> new CurrentUser("user-a", "test", "USER")), documents, originals, ProfileTestAccounts.WRITABLE);
        self.cleanupForAccountDeletion("user-a");
        assertThat(documents.find("user-a")).isEmpty();
        assertThat(documents.findRevision("user-a", 0)).isEmpty();
        assertThat(originals.list("user-a")).isEmpty();
        self.cleanupForAccountDeletion("user-a"); // Repeat self-clear is safe.
    }
    @Test void structuredDetailsExposeOnlyConfirmedFactsAndKeepHistoricalEvidence() {
        try (var validator = jakarta.validation.Validation.buildDefaultValidatorFactory()) {
            var profiles = new com.jobassistant.modules.profile.service.ProfileService(
                ProfileTestAccounts.user(() -> new CurrentUser("user-a", "test", "USER")), new ProfileServiceTest.MemoryRepository(), validator.getValidator(), ProfileTestAccounts.WRITABLE);
            var candidate = ProfileServiceTest.entry("candidate", com.jobassistant.modules.profile.api.ProfileDocument.Module.SKILL, "待核对技能", false);
            var original = ProfileServiceTest.complete();
            var entries = new java.util.ArrayList<>(original.experiences()); entries.add(candidate);
            profiles.save(ProfileServiceTest.withEntries(original, entries), 0);
            var details = profiles.getConfirmedDetails("user-a");
            assertThat(details.experiences()).hasSize(2).allMatch(com.jobassistant.modules.profile.api.ProfileDocument.Experience::confirmed);
            assertThat(details.experiences().getLast().mastery()).isEqualTo(com.jobassistant.modules.profile.api.ProfileDocument.Mastery.UNSPECIFIED);
            profiles.save(com.jobassistant.modules.profile.api.ProfileDocument.empty(), 1);
            assertThat(profiles.getConfirmedDetailsAt("user-a", 1)).isEqualTo(details);
            assertThat(profiles.getConfirmedDetails("user-a").experiences()).isEmpty();
        }
    }
}
