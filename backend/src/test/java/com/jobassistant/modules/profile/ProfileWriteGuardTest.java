package com.jobassistant.modules.profile;

import com.jobassistant.modules.account.api.CurrentUser;
import com.jobassistant.modules.account.api.orchestration.AccountWriteGuard;
import com.jobassistant.modules.profile.repository.*;
import com.jobassistant.modules.profile.service.*;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProfileWriteGuardTest {
    @Test void aNonWritableAccountCannotSaveMigratePublishOrDeleteOriginals() {
        try (var validation = Validation.buildDefaultValidatorFactory()) {
            var accounts = ProfileTestAccounts.user(() -> new CurrentUser("user-a", "test", "USER"));
            var documents = mock(ProfileRepository.class); var files = mock(PdfOriginalRepository.class); var guard = mock(AccountWriteGuard.class);
            doThrow(new SecurityException("fixture account deleting")).when(guard).requireActiveUserForWrite("user-a");
            var profiles = new ProfileService(accounts, documents, validation.getValidator(), guard);
            var originals = new PdfOriginalService(profiles, files);
            assertThatThrownBy(() -> profiles.save(ProfileServiceTest.complete(), 0)).isInstanceOf(SecurityException.class);
            var transfer = new com.jobassistant.modules.profile.api.ProfileTransferApi.MigrationRequest("fixture-key", 0,
                com.jobassistant.modules.profile.api.ProfileTransferApi.Strategy.MERGE, ProfileServiceTest.complete());
            assertThatThrownBy(() -> new GuestMigrationService(profiles, documents).migrate(transfer)).isInstanceOf(SecurityException.class);
            assertThatThrownBy(() -> originals.store("fixture.pdf", new byte[]{1}, 1)).isInstanceOf(SecurityException.class);
            assertThatThrownBy(() -> originals.delete("file-id")).isInstanceOf(SecurityException.class);
            assertThatThrownBy(() -> new ProfileCleanupService(accounts, documents, files, guard).cleanupForAccountDeletion("user-a")).isInstanceOf(SecurityException.class);
            verifyNoInteractions(documents, files);
        }
    }
    @Test void accountGuardPrecedesAnyBRepositoryLockOrReadForWrites() {
        try (var validation = Validation.buildDefaultValidatorFactory()) {
            var documents = mock(ProfileRepository.class); var guard = mock(AccountWriteGuard.class);
            var profiles = new ProfileService(ProfileTestAccounts.user(() -> new CurrentUser("user-a", "test", "USER")), documents, validation.getValidator(), guard);
            profiles.save(ProfileServiceTest.complete(), 0);
            var order = inOrder(guard, documents);
            order.verify(guard).requireActiveUserForWrite("user-a"); order.verify(documents).find("user-a");
        }
    }
}
