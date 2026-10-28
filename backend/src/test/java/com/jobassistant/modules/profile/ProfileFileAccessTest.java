package com.jobassistant.modules.profile;

import com.jobassistant.modules.account.api.*;
import com.jobassistant.modules.account.api.orchestration.AccountWriteGuard;
import com.jobassistant.modules.profile.api.*;
import com.jobassistant.modules.profile.continuation.ProfileContinuationService;
import com.jobassistant.modules.profile.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProfileFileAccessTest {
    @Test void guestAndUserWithTheSameIdentifierHaveSeparateOriginalNamespaces() {
        var actor = new AtomicReference<>(CurrentActor.forGuest(new CurrentGuest("same-id", Instant.now().plusSeconds(600))));
        var accounts = mock(AccountApi.class); when(accounts.currentActor()).thenAnswer(call -> actor.get());
        var guard = mock(AccountWriteGuard.class); var continuation = mock(ProfileContinuationService.class);
        var beans = new StaticListableBeanFactory(); beans.addBean("continuation", continuation);
        var access = new ProfileFileAccess(accounts, guard, beans.getBeanProvider(ProfileContinuationService.class));
        var files = new PdfOriginalServiceTest.MemoryOriginals();
        var service = new PdfOriginalService(mock(ProfileService.class), files, access);
        var guestFile = service.store("fictional.pdf", new byte[]{1,2,3}, 1);
        verify(guard).requireActiveGuestForWrite("same-id");
        assertThat(service.read(guestFile.importId())).containsExactly(1,2,3);
        actor.set(CurrentActor.forUser(new CurrentUser("same-id", "test", "STUDENT")));
        assertThat(service.list()).isEmpty();
        assertThatThrownBy(() -> service.read(guestFile.importId())).hasMessageContaining("无权访问");
        files.moveGuestOriginals("same-id", "same-id");
        assertThat(service.read(guestFile.importId())).containsExactly(1,2,3);
        assertThat(files.list(ProfileOwner.guest("same-id"))).isEmpty();
    }
    @Test void closingGuestAccessDeniesReadsAndGuestGuardDeniesLatePublication() {
        var accounts = mock(AccountApi.class); when(accounts.currentActor()).thenReturn(CurrentActor.forGuest(new CurrentGuest("guest-a", Instant.now().plusSeconds(600))));
        var guard = mock(AccountWriteGuard.class); var continuation = mock(ProfileContinuationService.class);
        var beans = new StaticListableBeanFactory(); beans.addBean("continuation", continuation);
        var files = spy(new PdfOriginalServiceTest.MemoryOriginals());
        var service = new PdfOriginalService(mock(ProfileService.class), files, new ProfileFileAccess(accounts, guard, beans.getBeanProvider(ProfileContinuationService.class)));
        doThrow(ProfileException.conflict()).when(continuation).requireReadableGuest("guest-a");
        assertThatThrownBy(service::list).isInstanceOf(ProfileException.class);
        doThrow(new SecurityException("fixture guest bound")).when(guard).requireActiveGuestForWrite("guest-a");
        assertThatThrownBy(() -> service.store("fixture.pdf", new byte[]{1}, 1)).isInstanceOf(SecurityException.class);
        verifyNoInteractions(files);
    }
}
