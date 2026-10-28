package com.jobassistant.modules.profile;

import com.jobassistant.modules.account.api.orchestration.*;
import com.jobassistant.modules.profile.repository.*;
import com.jobassistant.modules.profile.service.ProfileAccountDeletionParticipant;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProfileAccountDeletionTest {
    private DeletionTaskContext grant(DeletionPhase phase) {
        return new DeletionTaskContext.Issuer().issue("fictional-deletion", "user-a", "profile", phase, "fixture-lease", 1, Instant.now().plusSeconds(60));
    }
    @Test void invalidOrStaleGrantsCannotReadOrDeleteAnyBData() {
        var authority = mock(AccountDeletionAuthority.class); var profiles = mock(ProfileRepository.class); var files = mock(PdfOriginalRepository.class);
        var participant = new ProfileAccountDeletionParticipant(authority, profiles, files);
        var context = grant(DeletionPhase.CLEANUP);
        doThrow(new SecurityException("expired fixture grant")).when(authority).lockForWrite(context, "profile", DeletionPhase.CLEANUP);
        assertThatThrownBy(() -> participant.cleanup(context)).isInstanceOf(SecurityException.class);
        verifyNoInteractions(profiles, files);
    }
    @Test void preparationChecksTheGrantAndRealStorageBeforeReportingComplete() {
        var authority = mock(AccountDeletionAuthority.class); var profiles = mock(ProfileRepository.class); var files = mock(PdfOriginalRepository.class);
        var context = grant(DeletionPhase.PREPARE);
        when(authority.sourceGuestIds(context, "profile")).thenReturn(List.of("bound-guest"));
        var participant = new ProfileAccountDeletionParticipant(authority, profiles, files);
        assertThat(participant.prepare(context).state()).isEqualTo(DeletionParticipantResult.State.COMPLETED);
        var order = inOrder(authority, profiles, files);
        order.verify(authority).lockForWrite(context, "profile", DeletionPhase.PREPARE);
        order.verify(authority).sourceGuestIds(context, "profile");
        order.verify(files).list("user-a"); order.verify(profiles).find("user-a");
        verify(files, never()).deleteAll(anyString()); verify(profiles, never()).delete(anyString());
    }
    @Test void cleanupIsOwnerScopedIdempotentAndDoesNotTrustGuestIdsAsUserIds() {
        var authority = mock(AccountDeletionAuthority.class); var profiles = new ProfileServiceTest.MemoryRepository(); var files = new PdfOriginalServiceTest.MemoryOriginals();
        profiles.save("user-a", 0, ProfileServiceTest.complete()); profiles.save("bound-guest", 0, ProfileServiceTest.complete());
        var context = grant(DeletionPhase.CLEANUP);
        when(authority.sourceGuestIds(context, "profile")).thenReturn(List.of("bound-guest"));
        var participant = new ProfileAccountDeletionParticipant(authority, profiles, files);
        assertThat(participant.cleanup(context).state()).isEqualTo(DeletionParticipantResult.State.COMPLETED);
        participant.cleanup(context);
        assertThat(profiles.find("user-a")).isEmpty(); assertThat(profiles.findRevision("user-a", 0)).isEmpty();
        assertThat(profiles.find("bound-guest")).isPresent(); // Current tables have USER owners only, no GUEST namespace.
    }
}
