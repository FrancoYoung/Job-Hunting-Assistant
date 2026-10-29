package com.jobassistant.modules.resume;

import com.jobassistant.modules.account.api.*;
import com.jobassistant.modules.account.api.orchestration.AccountWriteGuard;
import com.jobassistant.modules.account.api.orchestration.AccountDeletionAuthority;
import com.jobassistant.modules.account.api.orchestration.DeletionParticipantResult;
import com.jobassistant.modules.account.api.orchestration.DeletionPhase;
import com.jobassistant.modules.account.api.orchestration.DeletionTaskContext;
import com.jobassistant.modules.resume.api.v1.*;
import com.jobassistant.modules.resume.api.v1.ExportModels.ExportView;
import com.jobassistant.modules.resume.api.v1.WorkspaceModels.*;
import com.jobassistant.modules.resume.repository.ResumeExportRepository;
import com.jobassistant.modules.resume.repository.ResumePhotoRepository;
import com.jobassistant.modules.resume.repository.ResumeRepository;
import com.jobassistant.modules.resume.service.*;
import com.jobassistant.modules.resume.service.render.PhotoBytes;
import com.jobassistant.modules.resume.service.render.PythonResumePdfRenderer;
import com.jobassistant.modules.resume.service.render.RenderException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Real MySQL with a mocked E provider and synthetic solid-color PNGs, never real E/photo acceptance. */
@EnabledIfEnvironmentVariable(named = "RESUME_MYSQL_TEST", matches = "true")
class ResumePhotoPersistenceTest {
    private static final String ASSET = "synthetic-photo";
    static DriverManagerDataSource dataSource;
    static JdbcTemplate jdbc;
    static DataSourceTransactionManager transactions;
    final ThreadLocal<CurrentUser> identity = new ThreadLocal<>();
    final String alice = "p5-photo-a-" + UUID.randomUUID(), bob = "p5-photo-b-" + UUID.randomUUID();
    final Set<String> disabled = ConcurrentHashMap.newKeySet();
    final Clock clock = Clock.fixed(Instant.parse("2026-10-29T03:00:00Z"), ZoneOffset.UTC);
    final ResumePhotoProvider provider = mock(ResumePhotoProvider.class);
    @SuppressWarnings("unchecked") final ObjectProvider<ResumePhotoProvider> providers = mock(ObjectProvider.class);
    final List<CountDownLatch> releases = new ArrayList<>();
    ResumeRepository resumes;
    ResumePhotoRepository photos;
    MysqlResumeService workspace;
    ResumePhotoService service;

    final AccountApi accounts = new AccountApi() {
        public CurrentUser currentUser() {
            var user = identity.get();
            if (user == null) throw new ResumeException(401, "UNAUTHENTICATED", "No fixture identity");
            return user;
        }
        public CurrentActor currentActor() { return CurrentActor.forUser(currentUser()); }
        public void requireOwner(String kind, String owner) {
            if (!"USER".equals(kind) || !currentUser().userId().equals(owner)) throw ResumeException.missing();
        }
    };
    final AccountWriteGuard guard = owner -> {
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
        assertThat(jdbc.queryForObject("SELECT GET_LOCK(?,10)", Integer.class, "resume-p5-photo:" + owner)).isEqualTo(1);
        if (disabled.contains(owner)) throw new ResumeException(403, "ACCOUNT_NOT_ACTIVE", "Frozen fixture account");
    };

    @BeforeAll static void explicitDedicatedMysql() throws Exception {
        String url = System.getenv("DB_URL");
        assertThat(url).startsWith("jdbc:mysql://127.0.0.1:3307/job_assistant_resume_p2?");
        dataSource = new DriverManagerDataSource(url, System.getenv("DB_USER"), System.getenv("DB_PASSWORD"));
        jdbc = new JdbcTemplate(dataSource); transactions = new DataSourceTransactionManager(dataSource);
        try (var connection = dataSource.getConnection()) {
            assertThat(connection.getMetaData().getDatabaseProductName()).isEqualTo("MySQL");
            assertThat(connection.getCatalog()).isEqualTo("job_assistant_resume_p2");
        }
        Flyway.configure().dataSource(dataSource).cleanDisabled(true).validateMigrationNaming(true)
            .locations("classpath:db/migration/account", "classpath:db/migration/profile", "classpath:db/migration/jobs",
                "classpath:db/migration/resume", "classpath:db/migration/aitools").load().migrate();
    }

    @BeforeEach void setup() {
        act(alice); resumes = new ResumeRepository(jdbc); photos = new ResumePhotoRepository(jdbc);
        restartWorkspace(); service = new ResumePhotoService(workspace, accounts, providers);
        when(providers.getIfAvailable()).thenReturn(provider); when(provider.ready()).thenReturn(true);
        when(provider.list(alice)).thenAnswer(call -> {
            assertThat(identity.get()).as("E port receives explicit trusted owner, not request ThreadLocal").isNull();
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return List.of(new ResumePhotoProvider.Choice(ASSET, "非真人纯色 PNG 测试样例", asset(alice, ASSET, 17).photo().sha256(), 32, 40));
        });
        when(provider.read(alice, ASSET)).thenAnswer(call -> {
            assertThat(identity.get()).isNull();
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return asset(alice, ASSET, 17);
        });
    }

    @AfterEach void cleanupOnlyFixtureOwners() {
        releases.forEach(CountDownLatch::countDown);
        if (service != null) service.close();
        if (resumes != null) new TransactionTemplate(transactions).executeWithoutResult(s -> {
            resumes.deleteOwner(alice); resumes.deleteOwner(bob);
        });
        identity.remove();
    }

    @Test void listingAndPreviewNeverApplyPhotoOrCreatePrivateSnapshot() {
        var base = saved();
        assertThat(service.options(base.resumeId()).ready()).isTrue();
        assertThat(service.options(base.resumeId()).items()).extracting(ResumePhotoProvider.Choice::assetId).containsExactly(ASSET);
        assertThat(service.options(base.resumeId()).items().getFirst().sha256()).isEqualTo(asset(alice, ASSET, 17).photo().sha256());
        assertThat(service.preview(base.resumeId(), ASSET, asset(alice, ASSET, 17).photo().sha256())).containsExactly(asset(alice, ASSET, 17).bytes());
        assertThat(workspace.get(base.resumeId()).content().revision()).isEqualTo(base.revision());
        assertThat(workspace.get(base.resumeId()).content().document().photo()).isNull();
        assertThat(photoCount(base.resumeId())).isZero();
    }

    @Test void explicitApplyAddsRevisionWithinSameVersionAndFreezesExactPrivateBytes() {
        var base = saved(); var original = workspace.get(base.resumeId()).content().document();
        var applied = service.apply(base.resumeId(), apply(base));
        var content = workspace.get(base.resumeId()).content();
        assertThat(applied.versionId()).isEqualTo(base.versionId());
        assertThat(applied.revision()).isNotEqualTo(base.revision());
        assertThat(content.document().header()).isEqualTo(original.header());
        assertThat(content.document().sections()).isEqualTo(original.sections());
        assertThat(content.document().photo()).isEqualTo(asset(alice, ASSET, 17).photo());
        assertThat(photos.read(alice, base.resumeId(), content.document().photo())).containsExactly(asset(alice, ASSET, 17).bytes());
        assertThat(workspace.revision(base.resumeId(), base.versionId(), base.revision()).document().photo()).isNull();
        assertThat(resumes.listVersions(base.resumeId())).hasSize(1);
        assertThat(photoCount(base.resumeId())).isEqualTo(1);
    }

    @Test void sameOperationReplayAfterNewEditAndUnavailableEStillReturnsOriginalReceipt() {
        var base = saved(); var request = apply(base); var applied = service.apply(base.resumeId(), request);
        var edit = workspace.save(base.resumeId(), new SaveRequest(operation(), applied.versionId(), applied.revision(), ResumePersistenceTest.manual("应用照片后手工修改并移除照片")));
        service.close(); restartWorkspace(); service = new ResumePhotoService(workspace, accounts, providers);
        when(providers.getIfAvailable()).thenThrow(new IllegalStateException("fictional E unavailable"));
        assertThat(service.apply(base.resumeId(), request)).isEqualTo(applied);
        assertThat(workspace.get(base.resumeId()).content().revision()).isEqualTo(edit.revision());
        verify(provider, times(1)).read(alice, ASSET);
        assertThat(photoCount(base.resumeId())).isEqualTo(1);
    }

    @Test void reusingOperationForAnotherAssetFailsBeforeAnotherProviderRead() {
        var base = saved(); var request = apply(base); service.apply(base.resumeId(), request);
        error("IDEMPOTENCY_CONFLICT", () -> service.apply(base.resumeId(), new PhotoModels.Apply(request.operationId(), request.expectedVersionId(), request.expectedRevision(), "other-asset", request.expectedSha256())));
        error("IDEMPOTENCY_CONFLICT", () -> service.apply(base.resumeId(), new PhotoModels.Apply(request.operationId(), request.expectedVersionId(), request.expectedRevision(), ASSET, asset(alice, ASSET, 93).photo().sha256())));
        verify(provider, times(1)).read(anyString(), anyString());
    }

    @Test void providerCannotReturnAnotherOwnersAssetOrAnotherAssetIdentity() {
        var base = saved();
        for (var returned : List.of(asset(bob, ASSET, 17), asset(alice, "other-asset", 17))) {
            doReturn(returned).when(provider).read(alice, ASSET);
            var request = apply(base);
            error("RESOURCE_NOT_FOUND", () -> service.apply(base.resumeId(), request));
            assertThat(resumes.findOperation(alice, request.operationId())).isEmpty();
        }
        assertThat(photoCount(base.resumeId())).isZero();
        assertThat(workspace.get(base.resumeId()).content().revision()).isEqualTo(base.revision());
    }

    @Test void changingExternalBytesUnderSameAssetIdDoesNotRewritePriorRevision() {
        var base = saved(); var first = service.apply(base.resumeId(), apply(base));
        var oldPhoto = workspace.get(base.resumeId()).content().document().photo();
        doReturn(asset(alice, ASSET, 93)).when(provider).read(alice, ASSET);
        var second = service.apply(base.resumeId(), apply(first, 93));
        var newPhoto = workspace.get(base.resumeId()).content().document().photo();
        assertThat(oldPhoto.sha256()).isNotEqualTo(newPhoto.sha256());
        assertThat(photos.read(alice, base.resumeId(), oldPhoto)).containsExactly(asset(alice, ASSET, 17).bytes());
        assertThat(photos.read(alice, base.resumeId(), newPhoto)).containsExactly(asset(alice, ASSET, 93).bytes());
        assertThat(workspace.revision(base.resumeId(), first.versionId(), first.revision()).document().photo()).isEqualTo(oldPhoto);
        assertThat(second.versionId()).isEqualTo(first.versionId()); assertThat(photoCount(base.resumeId())).isEqualTo(2);
    }

    @Test void sourceChangedAfterSelectionCannotPreviewUnseenReplacementBytes() {
        var base = saved(); var selected = service.options(base.resumeId()).items().getFirst();
        doReturn(asset(alice, ASSET, 93)).when(provider).read(alice, ASSET);
        assertThatThrownBy(() -> service.preview(base.resumeId(), selected.assetId(), selected.sha256()))
            .isInstanceOfSatisfying(ResumeException.class, error -> {
                assertThat(error.status()).isEqualTo(409); assertThat(error.code()).isEqualTo("PHOTO_CHANGED");
            });
        assertThat(photoCount(base.resumeId())).isZero();
        assertThat(workspace.get(base.resumeId()).content().revision()).isEqualTo(base.revision());
    }

    @Test void sourceChangedAfterPreviewCannotApplyUntilUserSelectsItsNewHash() {
        var base = saved(); var request = apply(base);
        assertThat(service.preview(base.resumeId(), request.assetId(), request.expectedSha256())).containsExactly(asset(alice, ASSET, 17).bytes());
        doReturn(asset(alice, ASSET, 93)).when(provider).read(alice, ASSET);
        assertThatThrownBy(() -> service.apply(base.resumeId(), request)).isInstanceOfSatisfying(ResumeException.class, error -> {
            assertThat(error.status()).isEqualTo(409); assertThat(error.code()).isEqualTo("PHOTO_CHANGED");
        });
        assertThat(resumes.findOperation(alice, request.operationId())).isEmpty();
        assertThat(photoCount(base.resumeId())).isZero();
        assertThat(workspace.get(base.resumeId()).content().revision()).isEqualTo(base.revision());
        var newlySelected = apply(base, 93);
        assertThat(service.preview(base.resumeId(), newlySelected.assetId(), newlySelected.expectedSha256())).containsExactly(asset(alice, ASSET, 93).bytes());
        var applied = service.apply(base.resumeId(), newlySelected);
        assertThat(workspace.get(base.resumeId()).content().revision()).isEqualTo(applied.revision());
        assertThat(workspace.get(base.resumeId()).content().document().photo().sha256()).isEqualTo(newlySelected.expectedSha256());
    }

    @Test void deletedExternalSourceDoesNotPreventReadingHistoricalRendererBytes() {
        var base = saved(); var applied = service.apply(base.resumeId(), apply(base));
        doThrow(ResumeException.missing()).when(provider).read(anyString(), anyString());
        var historical = workspace.revision(base.resumeId(), applied.versionId(), applied.revision());
        var bytes = new ResumePhotoRepository(jdbc).read(alice, base.resumeId(), historical.document().photo());
        assertThat(bytes).containsExactly(asset(alice, ASSET, 17).bytes());
        assertThatCode(() -> PhotoBytes.validate(historical.document().photo(), bytes)).doesNotThrowAnyException();
        verify(provider, times(1)).read(alice, ASSET);
        // Actual renderer/PDF acceptance is separate; this verifies the immutable bytes supplied to it.
    }

    @Test void copyOwnsItsSnapshotAndSurvivesDeletionOfOriginalResume() {
        var base = saved(); var applied = service.apply(base.resumeId(), apply(base));
        var source = workspace.get(base.resumeId()).content();
        var copy = workspace.copy(base.resumeId(), new CopyRequest(operation(), "合成照片副本", applied.versionId(), applied.revision()));
        assertThat(photoCount(copy.resumeId())).isEqualTo(1);
        assertThat(photos.read(alice, copy.resumeId(), source.document().photo())).containsExactly(asset(alice, ASSET, 17).bytes());
        workspace.delete(base.resumeId(), new DeleteRequest(operation(), applied.versionId(), applied.revision()));
        assertThat(photoCount(base.resumeId())).isZero();
        assertThat(photos.read(alice, copy.resumeId(), source.document().photo())).containsExactly(asset(alice, ASSET, 17).bytes());
        assertThat(workspace.get(copy.resumeId()).content().document().photo()).isEqualTo(source.document().photo());
    }

    @Test void removingPhotoKeepsHistoricalBytesAndRestoringOldRevisionReusesThem() {
        var base = saved(); var applied = service.apply(base.resumeId(), apply(base));
        var photo = workspace.get(base.resumeId()).content().document().photo();
        var removed = workspace.save(base.resumeId(), new SaveRequest(operation(), applied.versionId(), applied.revision(), ResumePersistenceTest.manual("移除照片后的正文")));
        assertThat(workspace.get(base.resumeId()).content().document().photo()).isNull();
        assertThat(photos.read(alice, base.resumeId(), photo)).containsExactly(asset(alice, ASSET, 17).bytes());
        var restored = workspace.restore(base.resumeId(), new RestoreRequest(operation(), applied.versionId(), applied.revision(), removed.versionId(), removed.revision()));
        assertThat(restored.versionId()).isNotEqualTo(applied.versionId());
        assertThat(workspace.get(base.resumeId()).content().document().photo()).isEqualTo(photo);
        assertThat(photoCount(base.resumeId())).isEqualTo(1);
    }

    @Test void manualSaveDuringProviderReadWinsAndPhotoApplyHasRevisionConflict() throws Exception {
        var base = saved(); var request = apply(base); var gate = blockProvider();
        try (var executor = Executors.newSingleThreadExecutor()) {
            var pending = executor.submit(() -> { act(alice); try { return service.apply(base.resumeId(), request); } finally { identity.remove(); } });
            assertThat(gate[0].await(5, TimeUnit.SECONDS)).isTrue();
            var manual = workspace.save(base.resumeId(), new SaveRequest(operation(), base.versionId(), base.revision(), ResumePersistenceTest.manual("照片读取期间手工保存")));
            gate[1].countDown();
            assertThatThrownBy(() -> pending.get(5, TimeUnit.SECONDS)).hasCauseInstanceOf(ResumeException.class)
                .satisfies(error -> assertThat(((ResumeException) error.getCause()).code()).isEqualTo("REVISION_CONFLICT"));
            assertThat(workspace.get(base.resumeId()).content().revision()).isEqualTo(manual.revision());
            assertThat(photoCount(base.resumeId())).isZero(); assertThat(resumes.findOperation(alice, request.operationId())).isEmpty();
        } finally { gate[1].countDown(); }
    }

    @Test void deleteDuringProviderReadWinsAndLateApplyCannotRecreateContent() throws Exception {
        var base = saved(); var request = apply(base); var gate = blockProviderIgnoringInterrupt();
        try (var executor = Executors.newSingleThreadExecutor()) {
            var pending = executor.submit(() -> { act(alice); try { return service.apply(base.resumeId(), request); } finally { identity.remove(); } });
            assertThat(gate[0].await(5, TimeUnit.SECONDS)).isTrue();
            workspace.delete(base.resumeId(), new DeleteRequest(operation(), base.versionId(), base.revision()));
            assertThat(service.cancelResume(base.resumeId())).as("Delete cancels but cannot terminate the fictional E provider").isFalse();
            assertThatThrownBy(() -> pending.get(5, TimeUnit.SECONDS)).hasCauseInstanceOf(ResumeException.class)
                .satisfies(error -> assertThat(((ResumeException) error.getCause()).code()).isEqualTo("PHOTO_INTERRUPTED"));
            assertThat(service.cancelResume(base.resumeId())).isFalse();
            gate[1].countDown(); ResumeGenerationPersistenceTest.eventually(() -> service.cancelResume(base.resumeId()));
            assertThat(photoCount(base.resumeId())).isZero(); assertThat(resumes.listVersions(base.resumeId())).isEmpty();
            assertThat(resumes.findOperation(alice, request.operationId())).isEmpty();
        } finally { gate[1].countDown(); }
    }

    @Test void accountCleanupWaitsForUncooperativePrivatePhotoReadAndThenRemovesAllOwnedData() throws Exception {
        var base = saved(); var gate = blockProviderIgnoringInterrupt();
        // A authority is a fixture here; separate participant tests cover authorization rejection and ordering.
        var participant = new ResumeDeletionParticipant(resumes, mock(AccountDeletionAuthority.class), transactions, clock);
        ReflectionTestUtils.setField(participant, "photoJobs", service);
        var issuer = new DeletionTaskContext.Issuer();
        var prepare = issuer.issue("photo-delete", alice, "resume", DeletionPhase.PREPARE, "fixture-claim", 1, clock.instant().plusSeconds(60));
        var cleanup = issuer.issue("photo-delete", alice, "resume", DeletionPhase.CLEANUP, "fixture-claim", 1, clock.instant().plusSeconds(60));
        try (var executor = Executors.newSingleThreadExecutor()) {
            var pending = executor.submit(() -> {
                act(alice); try { return service.preview(base.resumeId(), ASSET, asset(alice, ASSET, 17).photo().sha256()); }
                finally { identity.remove(); }
            });
            assertThat(gate[0].await(5, TimeUnit.SECONDS)).isTrue(); disabled.add(alice);
            assertThat(participant.prepare(prepare).state()).isEqualTo(DeletionParticipantResult.State.IN_PROGRESS);
            assertThatThrownBy(() -> pending.get(5, TimeUnit.SECONDS)).hasCauseInstanceOf(ResumeException.class);
            assertThat(participant.cleanup(cleanup).state()).isEqualTo(DeletionParticipantResult.State.IN_PROGRESS);
            assertThat(resumes.countOwnerData(alice)).isGreaterThan(0);
            gate[1].countDown(); ResumeGenerationPersistenceTest.eventually(() -> service.cancelOwner(alice));
            assertThat(participant.cleanup(cleanup).state()).isEqualTo(DeletionParticipantResult.State.COMPLETED);
            assertThat(resumes.countOwnerData(alice)).isZero(); assertThat(photoCount(base.resumeId())).isZero();
        } finally { gate[1].countDown(); }
    }

    @Test void malformedDigestDimensionAndOversizedImagesNeverPersistPhotoOrOperation() {
        var base = saved(); byte[] good = PhotoBytesTest.pngFixture(17), malformed = new byte[60], large = new byte[PhotoBytes.MAX_BYTES + 1];
        var invalid = List.of(
            new ResumePhotoProvider.Asset(alice, PhotoBytesTest.reference(ASSET, malformed, 32, 40), malformed),
            new ResumePhotoProvider.Asset(alice, new ResumeDocument.Photo(ASSET, "0".repeat(64), "image/png", 32, 40), good),
            new ResumePhotoProvider.Asset(alice, PhotoBytesTest.reference(ASSET, good, 33, 40), good),
            new ResumePhotoProvider.Asset(alice, PhotoBytesTest.reference(ASSET, large, 32, 40), large));
        for (var asset : invalid) {
            doReturn(asset).when(provider).read(alice, ASSET);
            var request = new PhotoModels.Apply(operation(), base.versionId(), base.revision(), ASSET, asset.photo().sha256());
            error("INVALID_PHOTO", () -> service.apply(base.resumeId(), request));
            assertThat(resumes.findOperation(alice, request.operationId())).isEmpty();
            assertThat(photoCount(base.resumeId())).isZero();
            assertThat(workspace.get(base.resumeId()).content().revision()).isEqualTo(base.revision());
        }
    }

    @Test void unavailableProviderLeavesManualEditingAvailableAndNoPhotoIsAutoSelected() {
        var base = saved(); when(providers.getIfAvailable()).thenReturn(null);
        assertThat(service.options(base.resumeId()).ready()).isFalse(); assertThat(service.options(base.resumeId()).items()).isEmpty();
        error("PHOTO_DEPENDENCY_NOT_READY", () -> service.apply(base.resumeId(), apply(base)));
        var edited = workspace.save(base.resumeId(), new SaveRequest(operation(), base.versionId(), base.revision(), ResumePersistenceTest.manual("照片不可用时仍可编辑")));
        assertThat(workspace.get(base.resumeId()).content().revision()).isEqualTo(edited.revision());
        assertThat(photoCount(base.resumeId())).isZero();
    }

    @Test void forgedPhotoReferenceInOrdinaryBrowserSaveIsNotAccepted() {
        var base = saved(); var original = workspace.get(base.resumeId()).content().document();
        var forged = new ResumeDocument(original.schemaVersion(), original.language(), original.header(), original.sections(), original.layout(), asset(alice, ASSET, 17).photo());
        error("PHOTO_DEPENDENCY_NOT_READY", () -> workspace.save(base.resumeId(), new SaveRequest(operation(), base.versionId(), base.revision(), forged)));
        assertThat(photoCount(base.resumeId())).isZero(); verify(provider, never()).read(anyString(), anyString());
    }

    @Test void crossOwnerCannotListPreviewOrApplyPhotosThroughAnotherUsersResume() {
        var base = saved(); act(bob);
        error("RESOURCE_NOT_FOUND", () -> service.options(base.resumeId()));
        error("RESOURCE_NOT_FOUND", () -> service.preview(base.resumeId(), ASSET, asset(alice, ASSET, 17).photo().sha256()));
        error("RESOURCE_NOT_FOUND", () -> service.apply(base.resumeId(), apply(base)));
        verifyNoInteractions(provider);
    }

    @Test void snapshotInsertionFailureRollsBackBytesRevisionAndOperationTogether() {
        var base = saved(); var request = apply(base);
        ReflectionTestUtils.setField(workspace, "photos", new ResumePhotoRepository(jdbc) {
            @Override public void freeze(String owner, String resume, ResumeDocument.Photo photo, byte[] bytes) {
                super.freeze(owner, resume, photo, bytes); throw new IllegalStateException("injected snapshot failure");
            }
        });
        assertThatThrownBy(() -> service.apply(base.resumeId(), request)).isInstanceOf(IllegalStateException.class);
        assertThat(photoCount(base.resumeId())).isZero(); assertThat(resumes.findOperation(alice, request.operationId())).isEmpty();
        assertThat(workspace.get(base.resumeId()).content().revision()).isEqualTo(base.revision());
    }

    @Test void deletedResumeDoesNotReplayPhotoReceiptOrRetainPrivateBytes() {
        var base = saved(); var request = apply(base); var applied = service.apply(base.resumeId(), request);
        workspace.delete(base.resumeId(), new DeleteRequest(operation(), applied.versionId(), applied.revision()));
        error("RESOURCE_NOT_FOUND", () -> service.apply(base.resumeId(), request));
        assertThat(photoCount(base.resumeId())).isZero(); verify(provider, times(1)).read(alice, ASSET);
    }

    @Test void accountPrepareDeletionPurgesSnapshotsBeforeFinalOwnerCleanup() {
        var base = saved(); service.apply(base.resumeId(), apply(base));
        new TransactionTemplate(transactions).executeWithoutResult(s -> resumes.prepareOwnerDeletion(alice, clock.instant()));
        assertThat(photoCount(base.resumeId())).isZero();
        new TransactionTemplate(transactions).executeWithoutResult(s -> resumes.deleteOwner(alice));
        assertThat(resumes.countOwnerData(alice)).isZero();
    }

    @Test void frozenAccountCannotApplyAndCorruptedStoredBytesAreRejectedAtRead() {
        var base = saved(); disabled.add(alice);
        error("ACCOUNT_NOT_ACTIVE", () -> service.apply(base.resumeId(), apply(base))); disabled.remove(alice);
        var applied = service.apply(base.resumeId(), apply(base)); var photo = workspace.get(base.resumeId()).content().document().photo();
        jdbc.update("UPDATE resume_photo_snapshot SET png_bytes=? WHERE resume_id=?", new byte[60], base.resumeId());
        assertThatThrownBy(() -> photos.read(alice, base.resumeId(), photo)).isInstanceOfSatisfying(RenderException.class,
            error -> assertThat(error.code()).isEqualTo("INVALID_PHOTO"));
        assertThat(workspace.get(base.resumeId()).content().revision()).isEqualTo(applied.revision());
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "RESUME_PDF_TEST", matches = "true")
    void appliedAndRemovedSyntheticPhotoProduceRealSinglePagePdfsAndKeepHistoryStable() throws Exception {
        var base = saved(); var applied = service.apply(base.resumeId(), apply(base));
        var photo = workspace.get(base.resumeId()).content().document().photo();
        var snapshot = photos.read(alice, base.resumeId(), photo);
        doThrow(ResumeException.missing()).when(provider).read(anyString(), anyString());
        var exports = new ResumeExportRepository(jdbc);
        var renderer = new PythonResumePdfRenderer("", System.getenv().getOrDefault("RESUME_PDF_PYTHON", "python3"), 50);
        var pdf = new PdfExportService(exports, resumes, accounts, guard, renderer, transactions, clock);
        ReflectionTestUtils.setField(pdf, "photos", photos);
        try {
            pdf.start(); assertThat(exports.ownsCoordinator()).isTrue();
            identity.remove(); // Trusted export work uses persisted owner; there is no inherited HTTP principal.
            var withPhoto = awaitPdf(pdf, pdf.requestForGeneration(alice, base.resumeId(), applied.versionId(), applied.revision()));
            assertThat(withPhoto.status()).as("Real Python/XeLaTeX validates A4 and one page before success: %s", withPhoto.errorCode()).isEqualTo("SUCCEEDED");
            act(alice);
            var originalPdf = pdf.file(base.resumeId(), withPhoto.exportId(), true);
            var output = Path.of("../.cache/resume-p5/render"); Files.createDirectories(output);
            Files.write(output.resolve("applied-photo.pdf"), originalPdf.bytes());

            var removed = workspace.save(base.resumeId(), new SaveRequest(operation(), applied.versionId(), applied.revision(), ResumePersistenceTest.manual("虚构照片集成测试正文")));
            assertThat(workspace.get(base.resumeId()).content().document().photo()).isNull();
            identity.remove();
            var withoutPhoto = awaitPdf(pdf, pdf.requestForGeneration(alice, base.resumeId(), removed.versionId(), removed.revision()));
            assertThat(withoutPhoto.status()).as("Real render after photo removal: %s", withoutPhoto.errorCode()).isEqualTo("SUCCEEDED");
            act(alice);
            var removedPdf = pdf.file(base.resumeId(), withoutPhoto.exportId(), true);
            Files.write(output.resolve("removed-photo.pdf"), removedPdf.bytes());
            assertThat(removedPdf.sha256()).isNotEqualTo(originalPdf.sha256());
            assertThat(pdf.file(base.resumeId(), withPhoto.exportId(), true).sha256()).isEqualTo(originalPdf.sha256());
            assertThat(pdf.file(base.resumeId(), withPhoto.exportId(), true).bytes()).containsExactly(originalPdf.bytes());
            assertThat(photos.read(alice, base.resumeId(), photo)).containsExactly(snapshot);
            assertThat(workspace.revision(base.resumeId(), applied.versionId(), applied.revision()).document().photo()).isEqualTo(photo);
            verify(provider, times(1)).read(alice, ASSET);
        } finally { pdf.close(); act(alice); }
    }

    private ExportView awaitPdf(PdfExportService pdf, ExportView task) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(55);
        ExportView latest;
        do {
            latest = pdf.getForGeneration(alice, task.resumeId(), task.exportId());
            if (Set.of("SUCCEEDED", "FAILED", "CANCELLED").contains(latest.status())) return latest;
            Thread.sleep(100);
        } while (System.nanoTime() < deadline);
        fail("Real PDF export exceeded its renderer deadline");
        return latest;
    }

    @SuppressWarnings("unchecked") private void restartWorkspace() {
        workspace = new MysqlResumeService(resumes, accounts, guard, transactions, clock);
        ReflectionTestUtils.setField(workspace, "photos", photos);
        ObjectProvider<ResumePhotoService> photoJobs = mock(ObjectProvider.class);
        when(photoJobs.getIfAvailable()).thenAnswer(call -> service);
        ReflectionTestUtils.setField(workspace, "photoJobs", photoJobs);
    }
    private void act(String owner) { identity.set(new CurrentUser(owner, "fictional", "STUDENT")); }
    private String operation() { return "photo-op-" + UUID.randomUUID(); }
    private MutationReceipt saved() {
        var draft = workspace.create(new CreateRequest(operation(), "非真人照片测试简历"));
        return workspace.save(draft.resumeId(), new SaveRequest(operation(), null, null, ResumePersistenceTest.manual("虚构照片集成测试正文")));
    }
    private PhotoModels.Apply apply(MutationReceipt base) { return apply(base, 17); }
    private PhotoModels.Apply apply(MutationReceipt base, int color) {
        return new PhotoModels.Apply(operation(), base.versionId(), base.revision(), ASSET, asset(alice, ASSET, color).photo().sha256());
    }
    private long photoCount(String resume) { return jdbc.queryForObject("SELECT COUNT(*) FROM resume_photo_snapshot WHERE resume_id=?", Long.class, resume); }
    private static ResumePhotoProvider.Asset asset(String owner, String id, int color) {
        var bytes = PhotoBytesTest.pngFixture(color);
        return new ResumePhotoProvider.Asset(owner, PhotoBytesTest.reference(id, bytes, 32, 40), bytes);
    }
    private static void error(String expected, Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ResumeException.class, error -> assertThat(error.code()).isEqualTo(expected));
    }
    private CountDownLatch[] blockProvider() {
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1); releases.add(release);
        doAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            entered.countDown(); assertThat(release.await(5, TimeUnit.SECONDS)).isTrue(); return asset(alice, ASSET, 17);
        }).when(provider).read(alice, ASSET);
        return new CountDownLatch[]{entered, release};
    }
    private CountDownLatch[] blockProviderIgnoringInterrupt() {
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1); releases.add(release);
        doAnswer(call -> {
            entered.countDown(); boolean interrupted = false;
            while (true) try { release.await(); break; } catch (InterruptedException ignored) { interrupted = true; }
            if (interrupted) Thread.currentThread().interrupt(); return asset(alice, ASSET, 17);
        }).when(provider).read(alice, ASSET);
        return new CountDownLatch[]{entered, release};
    }
}
