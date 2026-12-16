package com.jobassistant.modules.resume;

import com.jobassistant.modules.account.api.*;
import com.jobassistant.modules.resume.api.*;
import com.jobassistant.modules.resume.api.ResumeModels.*;
import com.jobassistant.modules.resume.repository.*;
import com.jobassistant.modules.resume.service.*;
import com.jobassistant.modules.profile.api.*;
import com.jobassistant.modules.jobs.api.*;
import com.jobassistant.modules.aitools.api.*;
import org.junit.jupiter.api.*;
import tools.jackson.databind.ObjectMapper;
import java.util.*;
import java.util.function.Supplier;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.assertj.core.api.Assertions.*;

class ResumeWorkflowTest {
    final ResumeAccess access = mock(ResumeAccess.class);
    final ProfileApi profiles = mock(ProfileApi.class);
    final JobsApi jobs = mock(JobsApi.class);
    final AiToolsApi ai = mock(AiToolsApi.class);
    final ResumeStore store = new MemoryResumeStore();
    final ResumeService resumes = new ResumeService(store, access, profiles, jobs, new ObjectMapper(), new ResumeGenerationService());
    final ResumeVersionService versions = new ResumeVersionService(resumes, ai, profiles);
    final Design design = new Design("campus", 1, "#24594b", 11, 1.6, 18);
    ProfileDocument.Experience fact(String id, String title) { return new ProfileDocument.Experience(id, ProfileDocument.Module.PROJECT, "", title, "课程项目", "2025-01", "2025-06", "负责页面开发与接口联调。", true, ProfileDocument.Mastery.UNSPECIFIED, new ProfileDocument.Source(ProfileDocument.Origin.MANUAL, "负责页面开发与接口联调。")); }
    @BeforeEach void setup() {
        when(access.owner()).thenReturn("alice");
        doAnswer(call -> ((Supplier<?>)call.getArgument(1)).get()).when(access).write(eq("alice"), any());
        when(profiles.getConfirmedDetails("alice")).thenReturn(new ConfirmedProfile("p", "1", new ProfileDocument.Basics("测试同学", "", "test@example.test", "上海", true), List.of(fact("f1", "课程开发"), fact("f2", "接口联调")), ProfileDocument.empty().preferences(), new ProfileCheck(false, List.of())));
        when(profiles.getConfirmedSnapshot("alice")).thenReturn(new ProfileSnapshot("p", "1", List.of(new ProfileSnapshot.Fact("f1", "PROJECT", "负责页面开发与接口联调。", true), new ProfileSnapshot.Fact("f2", "PROJECT", "负责页面开发与接口联调。", true))));
        when(jobs.getTarget("target")).thenReturn(new JobTarget("target", "1", "前端实习", "RECRUITMENT", List.of("页面开发"), List.of()));
        when(ai.validateFacts(any(), anyList())).thenAnswer(call -> ((List<ResumeSnapshot.Section>)call.getArgument(1)).stream().map(s -> new CopilotModels.Check(s.sectionId(), "SUPPORTED", s.factIds(), "原文支持", List.of())).toList());
    }
    Create input(String requestId) { return new Create("测试简历", "target", List.of("f1"), "zh-CN", design, requestId); }
    @Test void photoSurvivesSaveCopyAiConfirmationAndHistoryRestoreWithoutEnteringAiFacts() throws Exception {
        var photo = ResumePhotoTest.fixture(25, 35);
        var withPhoto = new Design("campus-photo", 1, "#24594b", 11, 1.6, 18, photo);
        var created = resumes.create(new Create("照片简历", "target", List.of("f1"), "zh-CN", withPhoto, "photo-create"));
        assertThat(resumes.get(created.id()).versions().getFirst().design().photo()).isEqualTo(photo);
        assertThat(new ObjectMapper().writeValueAsString(snapshot(created))).doesNotContain("data:image", "widthMm");
        var copied = resumes.copy(created.id(), new Copy(created.revision(), "photo-copy"));
        assertThat(copied.versions().getFirst().design().photo()).isEqualTo(photo);
        proposal(created);
        var adopted = versions.confirm(created.id(), new Confirm(created.revision(), "task", List.of("added")));
        assertThat(resumes.version(created.id(), adopted.currentVersionId()).design().photo()).isEqualTo(photo);
        var current = resumes.version(created.id(), adopted.currentVersionId());
        var removed = resumes.save(created.id(), new Save(adopted.revision(), adopted.name(), current.snapshot(), current.contact(), design));
        assertThat(resumes.version(created.id(), removed.currentVersionId()).design().photo()).isNull();
        var restored = resumes.restore(created.id(), new Restore(removed.revision(), created.currentVersionId(), "restore-photo"));
        assertThat(resumes.version(created.id(), restored.currentVersionId()).design().photo()).isEqualTo(photo);
        when(access.owner()).thenReturn("bob"); assertThatThrownBy(() -> resumes.get(created.id())).isInstanceOf(ResumeException.class);
    }
    ResumeSnapshot snapshot(View v) { return resumes.getSnapshot(v.id(), v.currentVersionId()); }
    Save save(View v, ResumeSnapshot s) { var version = v.versions().stream().filter(x -> x.id().equals(v.currentVersionId())).findFirst().orElseThrow(); return new Save(v.revision(), v.name(), s, version.contact(), version.design()); }
    ChangeProposal proposal(View v) {
        var s = snapshot(v); var old = s.sections().getFirst();
        var updated = new ResumeSnapshot.Section(old.sectionId(), old.title(), "承担页面开发与接口联调工作。", old.factIds(), old.kind(), old.organization(), old.startDate(), old.endDate());
        var added = new ResumeSnapshot.Section("added", "接口联调", "负责页面开发与接口联调。", List.of("f2"), "PROJECT", "课程项目", "2025-01", "2025-06");
        var candidate = new ResumeSnapshot(s.resumeId(), s.versionId(), s.revision(), s.language(), s.targetId(), s.targetRevision(), s.profileRevision(), List.of(updated, added));
        var p = new ChangeProposal("task", s.versionId(), s.revision(), candidate, List.of("补入经历"), List.of()); when(ai.getProposal("task")).thenReturn(p); return p;
    }
    @Test void currentSnapshotTracksThePointerAndDoesNotReplaceArchivedSnapshots() {
        var initial = resumes.create(input("current"));
        var archived = resumes.getSnapshot(initial.id(), initial.currentVersionId());
        var restored = resumes.restore(initial.id(), new Restore(initial.revision(), initial.currentVersionId(), "new-current"));
        assertThat(resumes.getCurrentSnapshot(initial.id())).isEqualTo(snapshot(restored));
        assertThat(resumes.getCurrentSnapshot(initial.id()).versionId()).isNotEqualTo(archived.versionId());
        assertThat(resumes.getSnapshot(initial.id(), archived.versionId())).isEqualTo(archived);
        when(access.owner()).thenReturn("other-account");
        assertThatThrownBy(() -> resumes.getCurrentSnapshot(initial.id())).isInstanceOf(ResumeException.class);
    }
    @Test void pdfHeadersDescribeTheBytesAndAnEditDuringRenderingInvalidatesThem() {
        var created = resumes.create(input("pdf"));
        var current = created.versions().getFirst();
        var pdf = mock(PdfExportService.class);
        var controller = new com.jobassistant.modules.resume.web.ResumeController(resumes, versions, pdf);
        var rendered = new PdfExportService.RenderedPdf(new byte[]{1, 2, 3}, 2, 3);
        assertThatThrownBy(() -> controller.pdf(created.id(), current.id(), "outdated", true))
                .isInstanceOfSatisfying(ResumeException.class, e -> assertThat(e.code).isEqualTo("RESUME_PDF_STALE"));
        verifyNoInteractions(pdf);
        when(pdf.renderWithInfo(current)).thenReturn(rendered);
        var response = controller.pdf(created.id(), current.id(), current.snapshot().revision(), true);
        assertThat(response.getBody()).isEqualTo(rendered.bytes());
        assertThat(response.getHeaders().getFirst("X-Resume-Revision")).isEqualTo(current.snapshot().revision());
        assertThat(response.getHeaders().getFirst("X-Resume-Current")).isEqualTo("true");
        assertThat(response.getHeaders().getFirst("X-Resume-Pages")).isEqualTo("2");
        assertThat(response.getHeaders().getFirst("X-Resume-Last-Page-Lines")).isEqualTo("3");
        when(pdf.renderWithInfo(current)).thenAnswer(call -> {
            resumes.save(created.id(), new Save(created.revision(), "更新", current.snapshot(), current.contact(), current.design()));
            return rendered;
        });
        assertThatThrownBy(() -> controller.pdf(created.id(), current.id(), current.snapshot().revision(), true))
                .isInstanceOfSatisfying(ResumeException.class, e -> assertThat(e.status).isEqualTo(409));
        var edited = resumes.get(created.id());
        var old = edited.versions().getFirst();
        when(pdf.renderWithInfo(old)).thenReturn(rendered);
        resumes.restore(created.id(), new Restore(edited.revision(), old.id(), "new-current-pdf"));
        assertThat(controller.pdf(created.id(), current.id(), null, false).getHeaders().getFirst("X-Resume-Current")).isEqualTo("false");
        assertThatThrownBy(() -> controller.pdf(created.id(), current.id(), null, true)).isInstanceOf(ResumeException.class);
    }
    @Test void createIsIdempotentAndDoesNotInventOrShareFacts() {
        var v = resumes.create(input("request")); assertThat(resumes.create(input("request"))).isEqualTo(v);
        assertThat(snapshot(v).sections().getFirst().content()).isEqualTo(fact("f1", "课程开发").originalText());
        assertThat(snapshot(v).sections().getFirst().organization()).isEqualTo("课程项目");
        assertThatThrownBy(() -> resumes.create(new Create("其他内容", "target", List.of("f1"), "zh-CN", design, "request"))).isInstanceOf(ResumeException.class);
        assertThatThrownBy(() -> resumes.create(new Create("错误引用", "target", List.of("unknown"), "zh-CN", design, "unknown"))).isInstanceOf(ResumeException.class);
        when(access.owner()).thenReturn("bob"); assertThat(resumes.list()).isEmpty();
        assertThatThrownBy(() -> resumes.get(v.id())).isInstanceOf(ResumeException.class);
        verifyNoInteractions(ai);
    }
    @Test void importedHeadingAndExactDatesAppearOnceWithoutChangingTheUnderlyingEvidence() {
        var source = new ProfileDocument.Source(ProfileDocument.Origin.PDF_IMPORT, "识别原文");
        String metadata = "示例大学\r\n2023.9 - 2027.06\r\n";
        var education = new ProfileDocument.Experience("f", ProfileDocument.Module.EDUCATION, "", "示例大学", "", "2023-09", "2027-06",
                metadata + "软件工程本科", true, ProfileDocument.Mastery.UNSPECIFIED, source);
        var different = new ProfileDocument.Experience("other", ProfileDocument.Module.EDUCATION, "", "示例大学", "", "2022-09", "2027-06",
                metadata + "双学位", true, ProfileDocument.Mastery.UNSPECIFIED, source);
        var single = new ProfileDocument.Experience("single", ProfileDocument.Module.PROJECT, "", "作品", "", "", "",
                "作品\n", true, ProfileDocument.Mastery.UNSPECIFIED, source);
        var manual = new ProfileDocument.Experience("manual", ProfileDocument.Module.PROJECT, "", "作品", "", "", "",
                "作品\n保留手写正文", true, ProfileDocument.Mastery.UNSPECIFIED, new ProfileDocument.Source(ProfileDocument.Origin.MANUAL, ""));
        var profile = new ConfirmedProfile("p", "2", ProfileDocument.empty().basics(), List.of(education, different, single, manual),
                ProfileDocument.empty().preferences(), new ProfileCheck(true, List.of()));
        var generation = new ResumeGenerationService();
        var material = generation.materials(profile);
        assertThat(material.bodyOffsets()).containsExactlyInAnyOrderEntriesOf(Map.of("f", metadata.length(), "other", "示例大学\r\n".length()));
        var json = new ObjectMapper().valueToTree(material);
        assertThat(json.path("experiences").path(0).path("originalText").asText()).isEqualTo(education.originalText());
        assertThat(json.path("revision").asText()).isEqualTo("2");
        assertThat(json.path("bodyOffsets").path("f").asInt()).isEqualTo(metadata.length());
        var sections = generation.assemble(profile, List.of("f", "other", "single", "manual"));
        assertThat(sections).extracting(ResumeSnapshot.Section::content)
                .containsExactly("软件工程本科", "2023.9 - 2027.06\r\n双学位", single.originalText(), manual.originalText());
    }
    @Test void createChecksBothSourcesBeforeWritingButStillReplaysAcceptedRequests() {
        for (var pair : List.of(List.of("old", "1"), List.of("1", "old"))) {
            var stale = new Create("定向简历", "target", List.of("f2", "f1"), "zh-CN", design, "intent", null, pair.getFirst(), pair.getLast());
            assertThatThrownBy(() -> resumes.create(stale)).isInstanceOfSatisfying(ResumeException.class, e -> {
                assertThat(e.status).isEqualTo(409); assertThat(e.code).isEqualTo("RESUME_SOURCE_CHANGED");
            });
        }
        assertThat(resumes.list()).isEmpty();
        var valid = new Create("定向简历", "target", List.of("f2", "f1"), "zh-CN", design, "intent", null, "1", "1");
        var created = resumes.create(valid);
        assertThat(snapshot(created).sections()).extracting(ResumeSnapshot.Section::title).containsExactly("接口联调", "课程开发");
        reset(profiles, jobs);
        assertThat(resumes.create(valid)).isEqualTo(created);
        verifyNoInteractions(profiles, jobs);
        assertThat(new ObjectMapper().writeValueAsString(input("legacy"))).doesNotContain("expectedProfileRevision", "expectedTargetRevision");
    }
    @Test void firstContentCreatesOnceAndPreservesContactEditedInTheBlankWorkbench() {
        var contact = new Contact("自填姓名", "12345", "own@example.invalid", "杭州");
        var input = new Create("模板草稿", "target", List.of("f1"), "en", design, "first-content", contact);
        assertThat(resumes.list()).isEmpty();
        var saved = resumes.create(input);
        assertThat(resumes.create(input)).isEqualTo(saved);
        assertThat(resumes.list()).hasSize(1);
        var version = saved.versions().getFirst();
        assertThat(version.contact()).isEqualTo(contact);
        assertThat(version.design()).isEqualTo(design);
        assertThat(version.snapshot().language()).isEqualTo("en");
        assertThat(version.snapshot().sections()).hasSize(1);
        assertThat(profiles.getConfirmedDetails("alice").basics().name()).isEqualTo("测试同学");
    }
    @Test void emptyDraftNeverWritesAndOptionalContactKeepsLegacyCreateReceiptsCompatible() {
        assertThatThrownBy(() -> resumes.create(new Create("空白", "", List.of(), "zh-CN", design, "empty"))).isInstanceOf(ResumeException.class);
        assertThatThrownBy(() -> resumes.create(new Create("无效", "", List.of("f1"), "zh-CN", design, "bad-contact", new Contact(null, "", "", "")))).isInstanceOf(ResumeException.class);
        assertThat(resumes.list()).isEmpty();
        var mapper = new ObjectMapper();
        var oldBody = mapper.writeValueAsString(input("legacy"));
        assertThat(oldBody).doesNotContain("contact");
        var decoded = mapper.readValue(oldBody, Create.class);
        var saved = resumes.create(decoded);
        assertThat(saved.versions().getFirst().contact().name()).isEqualTo("测试同学");
        assertThat(resumes.create(input("legacy"))).isEqualTo(saved);
    }
    @Test void partialAdoptionRevalidatesSelectionAndRetryCreatesOnlyOneVersion() {
        var v = resumes.create(input("request")); var p = proposal(v);
        var accepted = versions.confirm(v.id(), new Confirm(v.revision(), "task", List.of("added")));
        assertThat(accepted.versions()).hasSize(2); assertThat(snapshot(accepted).sections()).hasSize(2);
        assertThat(snapshot(accepted).sections().getFirst().content()).isEqualTo(snapshot(v).sections().getFirst().content());
        assertThat(versions.confirm(v.id(), new Confirm(v.revision(), "task", List.of("added")))).isEqualTo(accepted);
        assertThatThrownBy(() -> versions.confirm(v.id(), new Confirm(v.revision(), "task", List.of(p.candidate().sections().getFirst().sectionId())))).isInstanceOf(ResumeException.class);
        verify(ai, times(1)).validateFacts(any(), argThat(sections -> sections.size() == 1 && sections.getFirst().sectionId().equals("added")));
    }
    @Test void adoptionReceiptSurvivesServiceRestartAndRestoreAndIsOwnerScoped() {
        var v = resumes.create(input("receipt")); proposal(v);
        assertThat(resumes.getProposalAdoption(v.id(), "task").status()).isEqualTo("NOT_ADOPTED");
        var accepted = versions.confirm(v.id(), new Confirm(v.revision(), "task", List.of("added")));
        var restarted = new ResumeService(store, access, profiles, jobs, new ObjectMapper(), new ResumeGenerationService());
        var receipt = restarted.getProposalAdoption(v.id(), "task");
        assertThat(receipt.status()).isEqualTo("ADOPTED"); assertThat(receipt.versionNumber()).isEqualTo(2);
        assertThat(receipt.versionId()).isEqualTo(accepted.currentVersionId()); assertThat(receipt.currentVersion()).isTrue();
        assertThat(restarted.getProposalAdoption(v.id(), "other-task").status()).isEqualTo("NOT_ADOPTED");
        resumes.restore(v.id(), new Restore(accepted.revision(), v.currentVersionId(), "restore-receipt"));
        assertThat(restarted.getProposalAdoption(v.id(), "task").currentVersion()).isFalse();
        assertThat(restarted.getProposalAdoption(v.id(), "task").versionId()).isEqualTo(receipt.versionId());
        when(access.owner()).thenReturn("bob");
        assertThatThrownBy(() -> restarted.getProposalAdoption(v.id(), "task")).isInstanceOf(ResumeException.class);
    }
    @Test void selectedUnicodeIdIsReadFromTheReceiptAfterEditsAndRestore() {
        var initial = resumes.create(input("partial-history"));
        var prepared = proposal(initial);
        var candidate = prepared.candidate();
        var added = candidate.sections().getLast();
        String id = "项目:🚀:记录";
        var unicode = new ResumeSnapshot.Section(id, added.title(), added.content(), added.factIds(), added.kind(),
            added.organization(), added.startDate(), added.endDate());
        var sections = List.of(candidate.sections().getFirst(), unicode);
        var updated = new ResumeSnapshot(candidate.resumeId(), candidate.versionId(), candidate.revision(), candidate.language(),
            candidate.targetId(), candidate.targetRevision(), candidate.profileRevision(), sections);
        when(ai.getProposal("task")).thenReturn(new ChangeProposal("task", prepared.baseVersionId(), prepared.baseRevision(),
            updated, prepared.changes(), prepared.conflicts()));
        var accepted = versions.confirm(initial.id(), new Confirm(initial.revision(), "task", List.of(id)));
        assertThat(snapshot(accepted).sections().getFirst()).isEqualTo(snapshot(initial).sections().getFirst());
        var saved = snapshot(accepted);
        var withoutAdded = new ResumeSnapshot(saved.resumeId(), saved.versionId(), saved.revision(), saved.language(),
            saved.targetId(), saved.targetRevision(), saved.profileRevision(), snapshot(initial).sections());
        var edited = resumes.save(initial.id(), save(accepted, withoutAdded));
        resumes.restore(initial.id(), new Restore(edited.revision(), initial.currentVersionId(), "after-partial"));
        var receipt = resumes.getProposalAdoption(initial.id(), "task");
        assertThat(receipt.selectedSectionIds()).containsExactly(id);
        assertThat(receipt.versionId()).isEqualTo(accepted.currentVersionId());
        assertThat(receipt.versionNumber()).isEqualTo(2);
        assertThat(receipt.currentVersion()).isFalse();
    }

    @Test void unknownFingerprintsKeepTheVersionButNeverInferSelectedSections() {
        var initial = resumes.create(input("old-format")); proposal(initial);
        assertThat(resumes.getProposalAdoption(initial.id(), "task").selectedSectionIds()).isNull();
        var accepted = versions.confirm(initial.id(), new Confirm(initial.revision(), "task", List.of("added")));
        for (String bad : java.util.Arrays.asList(null, "", "added,other", "1:a?", "1:🚀", "01:a", "1:b1:a", "1:a1:a", "1: ")) {
            replaceReceipt(initial.id(), bad, accepted.currentVersionId());
            var receipt = resumes.getProposalAdoption(initial.id(), "task");
            assertThat(receipt.status()).isEqualTo("ADOPTED");
            assertThat(receipt.versionId()).isEqualTo(accepted.currentVersionId());
            assertThat(receipt.selectedSectionIds()).as("fingerprint %s", bad).isNull();
        }
        for (String wrongVersion : List.of("missing-version", initial.currentVersionId())) {
            replaceReceipt(initial.id(), "5:added", wrongVersion);
            assertThatThrownBy(() -> resumes.getProposalAdoption(initial.id(), "task")).isInstanceOf(ResumeException.class);
            assertThatThrownBy(() -> versions.confirmAutomatic(initial.id(), "task")).isInstanceOf(ResumeException.class);
        }
        verify(ai, times(1)).validateFacts(any(), anyList());
        assertThat(resumes.get(initial.id()).versions()).hasSize(2);
    }

    private void replaceReceipt(String resumeId, String fingerprint, String recordedVersion) {
        var entry = resumes.owned(resumeId);
        var doc = resumes.decode(entry);
        var receipts = doc.receipts().stream().map(r -> "proposal:task".equals(r.key())
            ? new ResumeService.Receipt(r.key(), fingerprint, recordedVersion) : r).toList();
        var updated = new ResumeService.Document(doc.name(), doc.currentVersionId(), doc.versions(), receipts);
        store.save(resumeId, entry.owner(), entry.revision(), new ObjectMapper().writeValueAsString(updated));
    }
    @Test void unsupportedPartialResultNeverWritesAFormalVersion() {
        var v = resumes.create(input("request")); proposal(v);
        when(ai.validateFacts(any(), anyList())).thenReturn(List.of(new CopilotModels.Check("added", "UNSUPPORTED", List.of(), "证据不足", List.of())));
        assertThatThrownBy(() -> versions.confirm(v.id(), new Confirm(v.revision(), "task", List.of("added")))).isInstanceOfSatisfying(ResumeException.class, e -> assertThat(e.code).isEqualTo("RESUME_FACT_CHECK_FAILED"));
        assertThat(resumes.get(v.id())).isEqualTo(v);
    }
    @Test void concurrentManualAndAutomaticConfirmationShareOneAuditAndReceipt() throws Exception {
        var v = resumes.create(input("parallel")); proposal(v);
        var entered = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        doAnswer(call -> {
            entered.countDown();
            if (!release.await(5, java.util.concurrent.TimeUnit.SECONDS)) throw new AssertionError("超时");
            return List.of(new CopilotModels.Check("added", "SUPPORTED", List.of("f2"), "支持", List.of()));
        }).when(ai).validateFacts(any(), anyList());
        var input = new Confirm(v.revision(), "task", List.of("added"));
        var first = java.util.concurrent.CompletableFuture.supplyAsync(() -> versions.confirm(v.id(), input));
        try {
            assertThat(entered.await(3, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            assertThat(resumes.get(v.id()).revision()).isEqualTo(v.revision());
            var secondTab = new ResumeVersionService(resumes, ai, profiles);
            assertThatThrownBy(() -> secondTab.confirm(v.id(), input)).isInstanceOfSatisfying(ResumeException.class,
                ex -> assertThat(ex.code).isEqualTo("RESUME_CONFIRMING"));
            assertThatThrownBy(() -> secondTab.confirmAutomatic(v.id(), "task")).isInstanceOfSatisfying(ResumeException.class,
                ex -> assertThat(ex.code).isEqualTo("RESUME_CONFIRMING"));
            release.countDown();
            var saved = first.get(3, java.util.concurrent.TimeUnit.SECONDS);
            assertThat(saved.versions()).hasSize(2);
            secondTab.confirmAutomatic(v.id(), "task");
            assertThat(secondTab.confirm(v.id(), input)).isEqualTo(saved);
            verify(ai, times(1)).validateFacts(any(), anyList());
        } finally { release.countDown(); }
    }
    @Test void failedFactAuditReleasesReservationForDifferentManualSelection() {
        var v = resumes.create(input("retry")); proposal(v);
        when(ai.validateFacts(any(), anyList())).thenReturn(List.of(new CopilotModels.Check("added", "UNSUPPORTED", List.of(), "缺少依据", List.of())));
        assertThatThrownBy(() -> versions.confirm(v.id(), new Confirm(v.revision(), "task", List.of("added"))))
            .isInstanceOfSatisfying(ResumeException.class, ex -> assertThat(ex.status).isEqualTo(422));
        var originalId = snapshot(v).sections().getFirst().sectionId();
        when(ai.validateFacts(any(), anyList())).thenReturn(List.of(new CopilotModels.Check(originalId, "SUPPORTED", List.of("f1"), "支持", List.of())));
        var saved = versions.confirm(v.id(), new Confirm(v.revision(), "task", List.of(originalId)));
        assertThat(saved.versions()).hasSize(2);
        assertThat(snapshot(saved).sections()).extracting(ResumeSnapshot.Section::sectionId).containsExactly(originalId);
        verify(ai, times(2)).validateFacts(any(), anyList());
    }
    @Test void automaticConfirmationRequiresAuthorizedProposalAndUsesEveryActualDifference() {
        var v = resumes.create(input("auto"));
        var prepared = proposal(v);
        when(ai.getAutonomousProposal("task")).thenThrow(new com.jobassistant.shared.error.ModuleApiException(403, "AUTOMATION_NOT_AUTHORIZED", "没有自动授权"));
        assertThatThrownBy(() -> versions.confirmAutomatic(v.id(), "task")).isInstanceOf(com.jobassistant.shared.error.ModuleApiException.class);
        verify(ai, never()).validateFacts(any(), anyList());
        doReturn(prepared).when(ai).getAutonomousProposal("task");
        versions.confirmAutomatic(v.id(), "task");
        assertThat(snapshot(resumes.get(v.id())).sections()).isEqualTo(prepared.candidate().sections());
        assertThat(resumes.getProposalAdoption(v.id(), "task").selectedSectionIds()).containsExactlyElementsOf(
            prepared.candidate().sections().stream().map(ResumeSnapshot.Section::sectionId).sorted().toList());
        versions.confirmAutomatic(v.id(), "task");
        assertThat(resumes.get(v.id()).versions()).hasSize(2);
        verify(ai, times(1)).validateFacts(any(), anyList());
    }
    @Test void editDuringSlowValidationCannotBeOverwritten() {
        var v = resumes.create(input("request")); proposal(v); var before = snapshot(v);
        when(ai.validateFacts(any(), anyList())).thenAnswer(call -> {
            resumes.save(v.id(), save(v, before));
            return List.of(new CopilotModels.Check("added", "SUPPORTED", List.of("f2"), "支持", List.of()));
        });
        assertThatThrownBy(() -> versions.confirm(v.id(), new Confirm(v.revision(), "task", List.of("added")))).isInstanceOf(ResumeException.class);
        var after = resumes.get(v.id()); assertThat(after.versions()).hasSize(1); assertThat(snapshot(after).revision()).isNotEqualTo(before.revision());
    }
    @Test void changedFactsBlockPublication() {
        var v = resumes.create(input("request")); proposal(v);
        when(profiles.getConfirmedSnapshot("alice")).thenReturn(new ProfileSnapshot("p", "2", List.of()));
        assertThatThrownBy(() -> versions.confirm(v.id(), new Confirm(v.revision(), "task", List.of("added")))).isInstanceOf(ResumeException.class);
        assertThat(resumes.get(v.id()).versions()).hasSize(1);
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = { false, true })
    void changedTargetSkipsFactAuditForManualAndAutomaticConfirmation(boolean automatic) {
        var view = resumes.create(input("target-before-audit"));
        var prepared = proposal(view);
        when(ai.getAutonomousProposal("task")).thenReturn(prepared);
        when(jobs.getTarget("target")).thenReturn(new JobTarget("target", "2", "前端开发", "RECRUITMENT", List.of(), List.of()));

        assertThatThrownBy(() -> confirmSelected(view, automatic)).isInstanceOfSatisfying(ResumeException.class,
            error -> assertThat(error.code).isEqualTo("RESUME_STALE"));
        verify(ai, never()).validateFacts(any(), anyList());
        assertThat(resumes.get(view.id())).isEqualTo(view);
        assertThat(resumes.getProposalAdoption(view.id(), "task").status()).isEqualTo("NOT_ADOPTED");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = { false, true })
    void targetChangedDuringFactAuditCannotBePublished(boolean automatic) {
        var view = resumes.create(input("target-during-audit"));
        var prepared = proposal(view);
        when(ai.getAutonomousProposal("task")).thenReturn(prepared);
        doAnswer(call -> {
            when(jobs.getTarget("target")).thenReturn(new JobTarget("target", "2", "前端开发", "RECRUITMENT", List.of(), List.of()));
            return ((List<ResumeSnapshot.Section>) call.getArgument(1)).stream().map(s ->
                new CopilotModels.Check(s.sectionId(), "SUPPORTED", s.factIds(), "事实支持", List.of())).toList();
        }).when(ai).validateFacts(any(), anyList());

        assertThatThrownBy(() -> confirmSelected(view, automatic)).isInstanceOfSatisfying(ResumeException.class,
            error -> assertThat(error.code).isEqualTo("RESUME_STALE"));
        verify(ai, times(1)).validateFacts(any(), anyList());
        assertThat(resumes.get(view.id())).isEqualTo(view);
        assertThat(resumes.getProposalAdoption(view.id(), "task").status()).isEqualTo("NOT_ADOPTED");
    }

    private void confirmSelected(View view, boolean automatic) {
        if (automatic) versions.confirmAutomatic(view.id(), "task");
        else versions.confirm(view.id(), new Confirm(view.revision(), "task", List.of("added")));
    }

    @Test void restoreRetainsOriginalAndDesignAndCopyIsIndependent() {
        var v = resumes.create(input("request")); var p = proposal(v);
        var accepted = versions.confirm(v.id(), new Confirm(v.revision(), "task", List.of("added")));
        var restored = resumes.restore(v.id(), new Restore(accepted.revision(), v.currentVersionId(), "restore"));
        assertThat(restored.versions()).hasSize(3); assertThat(snapshot(restored).sections()).hasSize(1);
        assertThat(restored.versions().getLast().design()).isEqualTo(design);
        assertThat(resumes.restore(v.id(), new Restore(accepted.revision(), v.currentVersionId(), "restore"))).isEqualTo(restored);
        var copy = resumes.copy(v.id(), new Copy(restored.revision(), "copy")); assertThat(copy.id()).isNotEqualTo(v.id());
        resumes.delete(copy.id(), copy.revision()); assertThat(resumes.get(v.id())).isEqualTo(restored);
    }
    @Test void invalidStylesAndEmptyBodiesFailBeforeWrites() {
        assertThatThrownBy(() -> resumes.create(new Create("测试", "target", List.of("f1"), "zh-CN", new Design("minimal", 1, "url(x)", 11, 1.6, 18), "request"))).isInstanceOf(ResumeException.class);
        var v = resumes.create(input("request")); var s = snapshot(v);
        assertThatThrownBy(() -> resumes.save(v.id(), save(v, new ResumeSnapshot(s.resumeId(), s.versionId(), s.revision(), s.language(), s.targetId(), s.targetRevision(), s.profileRevision(), List.of())))).isInstanceOf(ResumeException.class);
        assertThat(resumes.get(v.id())).isEqualTo(v);
    }
}
