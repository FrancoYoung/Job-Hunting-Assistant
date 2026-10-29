package com.jobassistant.modules.resume;

import com.jobassistant.modules.account.api.*;
import com.jobassistant.modules.resume.api.v1.*;
import com.jobassistant.modules.resume.api.v1.WorkspaceModels.ResumeView;
import com.jobassistant.modules.resume.service.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.ObjectProvider;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Isolated D service with mocked workspace/E; no real photo service or model is used. */
class ResumePhotoServiceTest {
    final MysqlResumeService workspace = mock(MysqlResumeService.class);
    final AccountApi accounts = mock(AccountApi.class);
    final ResumePhotoProvider provider = mock(ResumePhotoProvider.class);
    @SuppressWarnings("unchecked") final ObjectProvider<ResumePhotoProvider> providers = mock(ObjectProvider.class);
    ResumePhotoService service;
    @BeforeEach void setup() {
        when(accounts.currentUser()).thenReturn(new CurrentUser("owner", "fictional", "STUDENT"));
        when(providers.getIfAvailable()).thenReturn(provider); when(provider.ready()).thenReturn(true);
        when(workspace.get("resume")).thenReturn(new ResumeView(null, null));
        service = new ResumePhotoService(workspace, accounts, providers);
    }
    @AfterEach void close() { service.close(); }

    @Test void providerResolutionExceptionMakesOptionsUnavailableWithoutMaskingOwnershipFailure() {
        when(providers.getIfAvailable()).thenThrow(new IllegalStateException("Fixture provider resolution unavailable"));
        assertThat(service.options("resume")).isEqualTo(new PhotoModels.Options(false, java.util.List.of()));
        when(workspace.get("forbidden")).thenThrow(ResumeException.missing());
        assertThatThrownBy(() -> service.options("forbidden")).isInstanceOfSatisfying(ResumeException.class,
            error -> assertThat(error.code()).isEqualTo("RESOURCE_NOT_FOUND"));
        verifyNoInteractions(provider);
    }

    @Test void deletionBetweenOwnershipReadAndCallRegistrationPreventsAnyPhotoRead() throws Exception {
        var authorized = new CountDownLatch(1); var resumeRequest = new CountDownLatch(1);
        when(workspace.get("resume")).thenAnswer(call -> {
            authorized.countDown(); assertThat(resumeRequest.await(3, TimeUnit.SECONDS)).isTrue();
            return new ResumeView(null, null);
        });
        var request = Executors.newSingleThreadExecutor();
        try {
            var pending = request.submit(() -> service.preview("resume", "synthetic", "a".repeat(64)));
            assertThat(authorized.await(2, TimeUnit.SECONDS)).isTrue();
            assertThat(service.cancelOwner("owner")).isTrue(); resumeRequest.countDown();
            assertThatThrownBy(() -> pending.get(3, TimeUnit.SECONDS)).hasCauseInstanceOf(ResumeException.class)
                .satisfies(error -> assertThat(((ResumeException) error.getCause()).code()).isEqualTo("PHOTO_INTERRUPTED"));
            verifyNoInteractions(provider); verify(providers, never()).getIfAvailable();
        } finally { resumeRequest.countDown(); request.shutdownNow(); }
    }

    @Test void completedProviderStillBlocksDeletionUntilPreviewConsumerReleasesPrivateBytes() throws Exception {
        byte[] bytes = PhotoBytesTest.pngFixture(17);
        var photo = PhotoBytesTest.reference("synthetic", bytes, 32, 40);
        when(provider.read("owner", "synthetic")).thenReturn(new ResumePhotoProvider.Asset("owner", photo, bytes));
        var consuming = new CountDownLatch(1); var finish = new CountDownLatch(1);
        var reads = new java.util.concurrent.atomic.AtomicInteger();
        when(workspace.get("resume")).thenAnswer(call -> {
            if (reads.incrementAndGet() == 2) { consuming.countDown(); assertThat(finish.await(3, TimeUnit.SECONDS)).isTrue(); }
            return new ResumeView(null, null);
        });
        var request = Executors.newSingleThreadExecutor();
        try {
            var pending = request.submit(() -> service.preview("resume", "synthetic", photo.sha256()));
            assertThat(consuming.await(2, TimeUnit.SECONDS)).isTrue();
            assertThat(service.cancelOwner("owner")).as("Provider has returned, but preview still holds bytes").isFalse();
            finish.countDown();
            assertThatThrownBy(() -> pending.get(3, TimeUnit.SECONDS)).hasCauseInstanceOf(ResumeException.class)
                .satisfies(error -> assertThat(((ResumeException) error.getCause()).code()).isEqualTo("PHOTO_INTERRUPTED"));
            assertThat(service.cancelOwner("owner")).isTrue();
            verify(workspace, never()).applyPhoto(anyString(), any(), any());
        } finally { finish.countDown(); request.shutdownNow(); }
    }
}
