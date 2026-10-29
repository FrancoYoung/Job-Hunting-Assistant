package com.jobassistant.modules.resume;

import com.jobassistant.modules.account.api.AccountApi;
import com.jobassistant.modules.account.api.CurrentUser;
import com.jobassistant.modules.jobs.api.JobTarget;
import com.jobassistant.modules.jobs.api.JobsApi;
import com.jobassistant.modules.profile.api.ProfileApi;
import com.jobassistant.modules.profile.api.ProfileSnapshot;
import com.jobassistant.modules.resume.api.v1.CandidateEnvelope;
import com.jobassistant.modules.resume.api.v1.ContractDigests;
import com.jobassistant.modules.resume.api.v1.ContractJson;
import com.jobassistant.modules.resume.api.v1.GenerationFactValidator;
import com.jobassistant.modules.resume.api.v1.InputBasis;
import com.jobassistant.modules.resume.api.v1.ResumeDocument;
import com.jobassistant.modules.resume.service.ResumeException;
import com.jobassistant.modules.resume.service.generation.GenerationModel;
import com.jobassistant.modules.resume.service.generation.GenerationPipeline;
import com.jobassistant.shared.error.ModuleNotReadyException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Deterministic fixtures only: these tests do not call a real model, B implementation or E validator. */
class GenerationPipelineTest {
    private static final Instant NOW = Instant.parse("2026-10-29T02:00:00Z");
    private static final String OWNER = "fixture-owner";
    private final ProfileApi profiles = mock(ProfileApi.class);
    private final JobsApi jobs = mock(JobsApi.class);
    private final AccountApi accounts = mock(AccountApi.class);
    private final GenerationModel model = mock(GenerationModel.class);
    private final GenerationFactValidator validator = mock(GenerationFactValidator.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<GenerationFactValidator> validators = mock(ObjectProvider.class);
    private final ObjectMapper json = new ObjectMapper();
    private final GenerationPipeline pipeline = new GenerationPipeline(profiles, jobs, accounts, model,
        validators, Clock.fixed(NOW, ZoneOffset.UTC));

    @BeforeEach void readyFixtureProviders() {
        when(accounts.currentUser()).thenReturn(new CurrentUser(OWNER, "not-a-resume-name", "USER"));
        when(model.configured()).thenReturn(true);
        when(validators.getIfAvailable()).thenReturn(validator);
        when(validator.ready()).thenReturn(true);
        when(profiles.getConfirmedSnapshot(OWNER)).thenReturn(profileFixture());
        when(jobs.getTarget("target-frontend")).thenReturn(frontendTargetFixture());
    }

    @Test void captureCopiesEveryPublishedFieldAndFreezesMutableProviderLists() {
        var facts = new ArrayList<>(profileFixture().facts());
        var core = new ArrayList<>(frontendTargetFixture().coreRequirements());
        var bonus = new ArrayList<>(frontendTargetFixture().bonusRequirements());
        var profile = new ProfileSnapshot("profile-fixture", "profile-r7", facts);
        var target = new JobTarget("target-frontend", "target-r3", "前端开发实习生", "JD", core, bonus);
        when(profiles.getConfirmedSnapshot(OWNER)).thenReturn(profile);
        when(jobs.getTarget("target-frontend")).thenReturn(target);

        var captured = pipeline.capture(OWNER, "target-frontend");
        assertThat(captured).isEqualTo(InputBasis.copyOf(profile, target));
        assertThat(captured.profile().facts()).allMatch(InputBasis.Fact::confirmed);
        assertThat(captured.profile().facts().getFirst().originalText()).contains("林知远");
        assertThat(ContractJson.write(captured)).doesNotContain("not-a-resume-name");
        facts.clear(); core.clear(); bonus.clear();
        assertThat(captured.profile().facts()).hasSize(3);
        assertThat(captured.target().coreRequirements()).containsExactly("负责前端页面开发", "熟悉 Vue");
        assertThat(captured.target().bonusRequirements()).containsExactly("能够推进性能提升 30%");
        assertThatThrownBy(() -> captured.profile().facts().clear()).isInstanceOf(UnsupportedOperationException.class);
        verify(accounts).currentUser();
        verify(profiles).getConfirmedSnapshot(OWNER);
        verify(jobs).getTarget("target-frontend");
        verify(model, never()).generate(anyString(), anyString());
    }

    @Test void callerCannotCaptureAnotherAccountsFacts() {
        assertFailure(() -> pipeline.capture("another-user", "target-frontend"), 404, "RESOURCE_NOT_FOUND");
        verifyNoInteractions(profiles, jobs, model, validators, validator);
    }

    @Test void targetOwnershipFailureFromPublicJobsApiIsNotBypassed() {
        var denied = new IllegalStateException("fixture: C denied the target for the current actor");
        when(jobs.getTarget("other-owner-target")).thenThrow(denied);
        assertThatThrownBy(() -> pipeline.capture(OWNER, "other-owner-target")).isSameAs(denied);
        verify(jobs).getTarget("other-owner-target");
        verify(model, never()).generate(anyString(), anyString());
        verify(validator, never()).validate(any(), any());
    }

    @Test void rejectsUnconfirmedFactsMissingFactsAndMismatchedTargetIdentity() {
        when(profiles.getConfirmedSnapshot(OWNER)).thenReturn(new ProfileSnapshot("profile-fixture", "r1",
            List.of(new ProfileSnapshot.Fact("unconfirmed", "项目", "尚未确认的项目描述", false))));
        assertFailure(() -> pipeline.capture(OWNER, "target-frontend"), 422, "INVALID_GENERATION_INPUT");
        when(profiles.getConfirmedSnapshot(OWNER)).thenReturn(new ProfileSnapshot("profile-fixture", "r1", List.of()));
        assertFailure(() -> pipeline.capture(OWNER, "target-frontend"), 422, "INVALID_GENERATION_INPUT");
        when(profiles.getConfirmedSnapshot(OWNER)).thenReturn(profileFixture());
        when(jobs.getTarget("target-frontend")).thenReturn(new JobTarget("a-different-target", "r1", "前端岗位", "JD", List.of("开发页面"), List.of()));
        assertFailure(() -> pipeline.capture(OWNER, "target-frontend"), 422, "INVALID_GENERATION_INPUT");
        verify(model, never()).generate(anyString(), anyString());
    }

    @Test void unimplementedConfirmedFactsFailAsSourceUnavailable() {
        when(profiles.getConfirmedSnapshot(OWNER)).thenThrow(new ModuleNotReadyException("profile"));
        assertFailure(() -> pipeline.capture(OWNER, "target-frontend"), 503, "SOURCE_UNAVAILABLE");
        verifyNoInteractions(jobs);
        verify(model, never()).generate(anyString(), anyString());
    }

    @Test void nullFactFromProviderIsRejectedAsInvalidInputInsteadOfEscapingAsServerError() {
        var malformedFacts = new ArrayList<ProfileSnapshot.Fact>();
        malformedFacts.add(null);
        when(profiles.getConfirmedSnapshot(OWNER)).thenReturn(new ProfileSnapshot("profile-fixture", "r1", malformedFacts));
        assertFailure(() -> pipeline.capture(OWNER, "target-frontend"), 422, "INVALID_GENERATION_INPUT");
        assertThat(pipeline.capabilities().sourceReady()).isFalse();
        verify(model, never()).generate(anyString(), anyString());
    }

    @Test void missingModelConfigurationRejectsBeforeReadingInput() {
        when(model.configured()).thenReturn(false);
        assertFailure(() -> pipeline.capture(OWNER, "target-frontend"), 503, "AI_NOT_CONFIGURED");
        verifyNoInteractions(profiles, jobs);
        verify(model, never()).generate(anyString(), anyString());
    }

    @Test void absentOrUnreadyValidatorRejectsBothCaptureAndGeneration() {
        when(validators.getIfAvailable()).thenReturn(null);
        assertFailure(() -> pipeline.capture(OWNER, "target-frontend"), 503, "VALIDATOR_UNAVAILABLE");
        assertFailure(() -> pipeline.generate(basisFixture()), 503, "VALIDATOR_UNAVAILABLE");
        when(validators.getIfAvailable()).thenReturn(validator);
        when(validator.ready()).thenReturn(false);
        assertFailure(() -> pipeline.capture(OWNER, "target-frontend"), 503, "VALIDATOR_UNAVAILABLE");
        assertFailure(() -> pipeline.generate(basisFixture()), 503, "VALIDATOR_UNAVAILABLE");
        verifyNoInteractions(profiles, jobs);
        verify(model, never()).generate(anyString(), anyString());
        verify(validator, never()).validate(any(), any());
    }

    @Test void modelReadinessExceptionFailsClosedAndAppearsInCapabilities() {
        when(model.configured()).thenThrow(new IllegalStateException("fixture model configuration unavailable"));
        assertFailure(() -> pipeline.capture(OWNER, "target-frontend"), 503, "AI_NOT_CONFIGURED");
        var status = pipeline.capabilities();
        assertThat(status.modelReady()).isFalse();
        assertThat(status.ready()).isFalse();
        assertThat(status.blockers()).hasSize(1);
        verify(model, never()).generate(anyString(), anyString());
    }

    @Test void validatorReadinessExceptionFailsClosedInAllEntryPoints() {
        when(validator.ready()).thenThrow(new IllegalStateException("fixture validator readiness unavailable"));
        assertFailure(() -> pipeline.capture(OWNER, "target-frontend"), 503, "VALIDATOR_UNAVAILABLE");
        assertFailure(() -> pipeline.generate(basisFixture()), 503, "VALIDATOR_UNAVAILABLE");
        var status = pipeline.capabilities();
        assertThat(status.validatorReady()).isFalse();
        assertThat(status.ready()).isFalse();
        assertThat(status.blockers()).hasSize(1);
        verify(model, never()).generate(anyString(), anyString());
        verify(validator, never()).validate(any(), any());
    }

    @Test void validatorProviderResolutionExceptionFailsClosedInAllEntryPoints() {
        when(validators.getIfAvailable()).thenThrow(new IllegalStateException("fixture provider resolution unavailable"));
        assertFailure(() -> pipeline.capture(OWNER, "target-frontend"), 503, "VALIDATOR_UNAVAILABLE");
        assertFailure(() -> pipeline.generate(basisFixture()), 503, "VALIDATOR_UNAVAILABLE");
        assertThat(pipeline.capabilities().validatorReady()).isFalse();
        verify(model, never()).generate(anyString(), anyString());
        verify(validator, never()).validate(any(), any());
    }

    @Test void capabilitiesReportIndependentBlockersWithoutGeneratingAnything() {
        when(profiles.getConfirmedSnapshot(OWNER)).thenThrow(new ModuleNotReadyException("profile"));
        when(model.configured()).thenReturn(false);
        when(validators.getIfAvailable()).thenReturn(null);
        var unavailable = pipeline.capabilities();
        assertThat(unavailable.sourceReady()).isFalse();
        assertThat(unavailable.modelReady()).isFalse();
        assertThat(unavailable.validatorReady()).isFalse();
        assertThat(unavailable.ready()).isFalse();
        assertThat(unavailable.blockers()).hasSize(3);
        verifyNoInteractions(jobs);
        verify(model, never()).generate(anyString(), anyString());
    }

    @Test void capabilitiesBecomeReadyOnlyWhenAllThreeProvidersAreReady() {
        var ready = pipeline.capabilities();
        assertThat(ready.sourceReady()).isTrue();
        assertThat(ready.modelReady()).isTrue();
        assertThat(ready.validatorReady()).isTrue();
        assertThat(ready.ready()).isTrue();
        assertThat(ready.blockers()).isEmpty();
    }

    @Test void validChineseFixtureIsPassedWholeToIndependentValidatorWithExactFrozenBasis() {
        var basis = basisFixture(); var document = documentFixture();
        var proof = passedFixtureProof(document, basis);
        when(model.generate(eq(GenerationPipeline.PROMPT), anyString())).thenReturn(ContractJson.write(document));
        when(validator.validate(eq(document), same(basis))).thenReturn(proof);
        Runnable validating = mock(Runnable.class);

        var result = pipeline.generate(basis, validating);

        assertThat(result.document()).isEqualTo(document);
        assertThat(result.validation()).isSameAs(proof);
        var submitted = ArgumentCaptor.forClass(ResumeDocument.class);
        verify(validator).validate(submitted.capture(), same(basis));
        assertThat(submitted.getValue().header()).isEqualTo(document.header());
        assertThat(submitted.getValue().header().contacts()).hasSize(1);
        assertThat(submitted.getValue().sections()).isEqualTo(document.sections());
        assertThat(submitted.getValue().sections().getFirst().entries().getFirst().period()).isEqualTo("2024-09—2025-06");
        var order = inOrder(model, validating, validator);
        order.verify(model).generate(eq(GenerationPipeline.PROMPT), anyString());
        order.verify(validating).run();
        order.verify(validator).validate(eq(document), same(basis));
    }

    @Test void differentTargetsProduceDifferentFrozenModelRequestsWithIdenticalProfileFacts() {
        var first = pipeline.capture(OWNER, "target-frontend");
        var backendTarget = new JobTarget("target-backend", "backend-r5", "后端开发实习生", "CATALOG",
            List.of("数据库设计", "接口实现"), List.of("测试经验"));
        when(jobs.getTarget("target-backend")).thenReturn(backendTarget);
        var second = pipeline.capture(OWNER, "target-backend");
        var document = documentFixture();
        when(model.generate(anyString(), anyString())).thenReturn(ContractJson.write(document));
        when(validator.validate(any(), any())).thenAnswer(call -> passedFixtureProof(call.getArgument(0), call.getArgument(1)));
        pipeline.generate(first); pipeline.generate(second);

        var requests = ArgumentCaptor.forClass(String.class);
        verify(model, times(2)).generate(eq(GenerationPipeline.PROMPT), requests.capture());
        var firstJson = json.readTree(requests.getAllValues().get(0));
        var secondJson = json.readTree(requests.getAllValues().get(1));
        assertThat(firstJson.get("confirmedBasis").get("profile")).isEqualTo(secondJson.get("confirmedBasis").get("profile"));
        assertThat(firstJson.at("/confirmedBasis/target/targetId").asText()).isEqualTo("target-frontend");
        assertThat(secondJson.at("/confirmedBasis/target/targetId").asText()).isEqualTo("target-backend");
        assertThat(firstJson.get("confirmedBasis").get("target")).isNotEqualTo(secondJson.get("confirmedBasis").get("target"));
        assertThat(json.treeToValue(firstJson.get("confirmedBasis"), InputBasis.class)).isEqualTo(first);
        assertThat(json.treeToValue(secondJson.get("confirmedBasis"), InputBasis.class)).isEqualTo(second);
        // The same mocked response deliberately makes no claim that a real model selected different priorities.
    }

    @Test void jobRequirementsCannotSupplyInventedVueOrThirtyPercentPersonalClaims() {
        for (String invented : List.of("负责前端开发，使用 Vue 完成组件开发。", "负责前端开发，使性能提升 30%。")) {
            stubMutatedModel(tree -> ((ObjectNode) tree.at("/sections/0/entries/0/bullets/0")).put("text", invented));
            assertFailure(() -> pipeline.generate(basisFixture()), 422, "AI_INVALID_CONTENT");
        }
        verify(validator, never()).validate(any(), any());
    }

    @Test void lexicalEvidenceMustBeInTheBulletsReferencedFactsNotJustAnywhereInTheProfile() {
        var source = profileFixture();
        var facts = new ArrayList<>(source.facts());
        facts.add(new ProfileSnapshot.Fact("other-vue-fact", "其他经历", "另一个项目使用 Vue。", true));
        var basis = InputBasis.copyOf(new ProfileSnapshot(source.profileId(), source.revision(), facts), frontendTargetFixture());
        stubMutatedModel(tree -> ((ObjectNode) tree.at("/sections/0/entries/0/bullets/0")).put("text", "负责前端开发并使用 Vue。"));
        assertFailure(() -> pipeline.generate(basis), 422, "AI_INVALID_CONTENT");
        verify(validator, never()).validate(any(), any());
    }

    @Test void unsupportedAtomsInHeaderContactsTitleSubtitleOrPeriodAreRejectedBeforeValidator() {
        for (String pointer : List.of("/header", "/header/contacts/0", "/sections/0/entries/0")) {
            var fields = switch (pointer) {
                case "/header" -> List.of("name", "headline");
                case "/header/contacts/0" -> List.of("value");
                default -> List.of("title", "subtitle", "period");
            };
            for (String field : fields) {
                stubMutatedModel(tree -> ((ObjectNode) tree.at(pointer)).put(field, "虚构 Vue 30%"));
                assertFailure(() -> pipeline.generate(basisFixture()), 422, "AI_INVALID_CONTENT");
            }
        }
        verify(validator, never()).validate(any(), any());
    }

    @Test void englishOnlyHeadlineModuleOrBodyCannotMasqueradeAsChineseResume() {
        var source = profileFixture(); var facts = new ArrayList<>(source.facts());
        facts.set(1, new ProfileSnapshot.Fact("fact-project", "项目经历", source.facts().get(1).originalText()
            + " Frontend Projects developed frontend", true));
        var basis = InputBasis.copyOf(new ProfileSnapshot(source.profileId(), source.revision(), facts), frontendTargetFixture());
        stubMutatedModel(tree -> ((ObjectNode) tree.get("header")).put("headline", "Frontend"));
        assertFailure(() -> pipeline.generate(basis), 422, "AI_INVALID_CONTENT");
        stubMutatedModel(tree -> ((ObjectNode) tree.at("/sections/0")).put("title", "Projects"));
        assertFailure(() -> pipeline.generate(basis), 422, "AI_INVALID_CONTENT");
        stubMutatedModel(tree -> ((ObjectNode) tree.at("/sections/0/entries/0/bullets/0")).put("text", "developed frontend"));
        assertFailure(() -> pipeline.generate(basis), 422, "AI_INVALID_CONTENT");
        verify(validator, never()).validate(any(), any());
    }

    @Test void longEnglishBodyWithOneHanCharacterStillFailsEvenWhenEveryWordHasFactSupport() {
        for (String englishBody : List.of(
                "的 Implemented responsive components and accessible pages with comprehensive automated testing and documented interface behavior.",
                "的 developed developed developed developed developed developed developed developed")) {
            var source = profileFixture(); var facts = new ArrayList<>(source.facts());
            facts.set(1, new ProfileSnapshot.Fact("fact-project", "项目经历", source.facts().get(1).originalText() + " " + englishBody, true));
            var basis = InputBasis.copyOf(new ProfileSnapshot(source.profileId(), source.revision(), facts), frontendTargetFixture());
            stubMutatedModel(tree -> ((ObjectNode) tree.at("/sections/0/entries/0/bullets/0")).put("text", englishBody));
            assertFailure(() -> pipeline.generate(basis), 422, "AI_INVALID_CONTENT");
        }
        verify(validator, never()).validate(any(), any());
    }

    @Test void chineseTechnicalDescriptionCountsLongTechnologyNamesAsWordsAndStillRequiresValidation() {
        String description = "使用 SpringBoot PostgreSQL TypeScript 开发接口。";
        var source = profileFixture(); var facts = new ArrayList<>(source.facts());
        facts.set(1, new ProfileSnapshot.Fact("fact-project", "项目经历", source.facts().get(1).originalText() + description, true));
        var basis = InputBasis.copyOf(new ProfileSnapshot(source.profileId(), source.revision(), facts), frontendTargetFixture());
        var tree = (ObjectNode) json.valueToTree(documentFixture());
        ((ObjectNode) tree.at("/sections/0/entries/0/bullets/0")).put("text", description);
        var document = json.treeToValue(tree, ResumeDocument.class);
        when(model.generate(anyString(), anyString())).thenReturn(ContractJson.write(document));
        var proof = passedFixtureProof(document, basis);
        when(validator.validate(eq(document), same(basis))).thenReturn(proof);

        var generated = pipeline.generate(basis);

        assertThat(generated.document()).isEqualTo(document);
        assertThat(generated.validation()).isSameAs(proof);
        verify(validator).validate(eq(document), same(basis));
    }

    @Test void oneChineseBulletCannotHideASecondEnglishOnlyBullet() {
        var source = profileFixture(); var facts = new ArrayList<>(source.facts());
        facts.set(1, new ProfileSnapshot.Fact("fact-project", "项目经历", source.facts().get(1).originalText() + " developed frontend", true));
        var basis = InputBasis.copyOf(new ProfileSnapshot(source.profileId(), source.revision(), facts), frontendTargetFixture());
        stubMutatedModel(tree -> ((tools.jackson.databind.node.ArrayNode) tree.at("/sections/0/entries/0/bullets"))
            .add(json.valueToTree(new ResumeDocument.Bullet("developed frontend", List.of("fact-project"), ResumeDocument.Verification.CONFIRMED))));
        assertFailure(() -> pipeline.generate(basis), 422, "AI_INVALID_CONTENT");
        verify(validator, never()).validate(any(), any());
    }

    @Test void unknownFactReferencesManualFlagsAndEmptyReferencesCannotReachValidation() {
        stubMutatedModel(tree -> ((ObjectNode) tree.at("/sections/0/entries/0/bullets/0")).putArray("factIds").add("unknown-fact"));
        assertFailure(() -> pipeline.generate(basisFixture()), 422, "AI_INVALID_CONTENT");
        stubMutatedModel(tree -> ((ObjectNode) tree.at("/sections/0/entries/0/bullets/0")).put("verification", "MANUAL_UNVERIFIED"));
        assertFailure(() -> pipeline.generate(basisFixture()), 422, "AI_INVALID_CONTENT");
        stubMutatedModel(tree -> {
            var bullet = (ObjectNode) tree.at("/sections/0/entries/0/bullets/0");
            bullet.put("verification", "MANUAL_UNVERIFIED"); bullet.putArray("factIds");
        });
        assertFailure(() -> pipeline.generate(basisFixture()), 422, "AI_INVALID_CONTENT");
        verify(validator, never()).validate(any(), any());
    }

    @Test void malformedFencedOversizedOrNonContractModelResponsesNeverReachValidation() {
        for (String raw : List.of("{", "{\"error\":\"INSUFFICIENT_FACTS\"}", "```json\n" + ContractJson.write(documentFixture()) + "\n```",
            "中".repeat(128 * 1024 / 3 + 1))) {
            when(model.generate(anyString(), anyString())).thenReturn(raw);
            assertFailure(() -> pipeline.generate(basisFixture()), 422, "AI_INVALID_CONTENT");
        }
        when(model.generate(anyString(), anyString())).thenReturn(null);
        assertFailure(() -> pipeline.generate(basisFixture()), 422, "AI_INVALID_CONTENT");
        stubMutatedModel(tree -> tree.put("validated", true));
        assertFailure(() -> pipeline.generate(basisFixture()), 422, "AI_INVALID_CONTENT");
        stubMutatedModel(tree -> tree.remove("photo"));
        assertFailure(() -> pipeline.generate(basisFixture()), 422, "AI_INVALID_CONTENT");
        verify(validator, never()).validate(any(), any());
    }

    @Test void modelCannotAttachAnUnapprovedPhoto() {
        stubMutatedModel(tree -> tree.set("photo", json.valueToTree(new ResumeDocument.Photo(
            "invented-asset", "a".repeat(64), "image/png", 100, 100))));
        assertFailure(() -> pipeline.generate(basisFixture()), 422, "AI_INVALID_CONTENT");
        verify(validator, never()).validate(any(), any());
    }

    @Test void modelFailureDoesNotFallBackToPassingOrInvokeValidator() {
        var failure = new ResumeException(503, "AI_TIMEOUT", "fixture model timeout");
        when(model.generate(anyString(), anyString())).thenThrow(failure);
        assertThatThrownBy(() -> pipeline.generate(basisFixture())).isSameAs(failure);
        verify(validator, never()).validate(any(), any());
    }

    @Test void nullRejectedOrUnavailableValidationNeverProducesAResult() {
        var basis = basisFixture(); var document = documentFixture();
        when(model.generate(anyString(), anyString())).thenReturn(ContractJson.write(document));
        assertFailure(() -> pipeline.generate(basis), 422, "FACT_VALIDATION_FAILED");
        for (var result : List.of(CandidateEnvelope.ValidationResult.REJECTED, CandidateEnvelope.ValidationResult.UNAVAILABLE)) {
            when(validator.validate(any(), any())).thenReturn(proof(document, basis, result, NOW));
            assertFailure(() -> pipeline.generate(basis), 422, "FACT_VALIDATION_FAILED");
        }
    }

    @Test void validatorExceptionNeverFallsBackToLocallyPassingEvidence() {
        when(model.generate(anyString(), anyString())).thenReturn(ContractJson.write(documentFixture()));
        when(validator.validate(any(), any())).thenThrow(new IllegalStateException("fixture semantic service timed out"));
        assertFailure(() -> pipeline.generate(basisFixture()), 503, "VALIDATOR_UNAVAILABLE");
        verify(validator).validate(eq(documentFixture()), eq(basisFixture()));
    }

    @Test void passedEvidenceMustBindTheEntireDocumentAndBothInputSnapshots() {
        var basis = basisFixture(); var document = documentFixture();
        var valid = passedFixtureProof(document, basis);
        when(model.generate(anyString(), anyString())).thenReturn(ContractJson.write(document));
        for (int mismatch = 0; mismatch < 3; mismatch++) {
            when(validator.validate(any(), any())).thenReturn(new CandidateEnvelope.ValidationEvidence(
                CandidateEnvelope.ValidationResult.PASSED,
                mismatch == 0 ? "0".repeat(64) : valid.contentSha256(),
                mismatch == 1 ? "0".repeat(64) : valid.profileSha256(),
                mismatch == 2 ? "0".repeat(64) : valid.targetSha256(), "fixture-validator-v1", NOW));
            assertFailure(() -> pipeline.generate(basis), 422, "FACT_VALIDATION_FAILED");
        }
    }

    @Test void staleOrFutureEvidenceCannotBeReplayed() {
        var basis = basisFixture(); var document = documentFixture();
        when(model.generate(anyString(), anyString())).thenReturn(ContractJson.write(document));
        for (Instant checkedAt : List.of(NOW.minusSeconds(301), NOW.plusSeconds(6))) {
            when(validator.validate(any(), any())).thenReturn(proof(document, basis, CandidateEnvelope.ValidationResult.PASSED, checkedAt));
            assertFailure(() -> pipeline.generate(basis), 422, "FACT_VALIDATION_FAILED");
        }
    }

    @Test void interruptedGenerationNeverCallsTheModelOrValidator() {
        Thread.currentThread().interrupt();
        try {
            assertFailure(() -> pipeline.generate(basisFixture()), 503, "AI_INTERRUPTED");
            verify(model, never()).generate(anyString(), anyString());
            verify(validator, never()).validate(any(), any());
        } finally {
            Thread.interrupted();
        }
    }

    @Test void interruptionDuringModelResponsePreventsFactValidation() {
        when(model.generate(anyString(), anyString())).thenAnswer(call -> {
            Thread.currentThread().interrupt();
            return ContractJson.write(documentFixture());
        });
        try {
            assertFailure(() -> pipeline.generate(basisFixture()), 503, "AI_INTERRUPTED");
            verify(validator, never()).validate(any(), any());
        } finally {
            Thread.interrupted();
        }
    }

    @Test void interruptionDuringValidationCannotAcceptEvenMatchingPassedEvidence() {
        when(model.generate(anyString(), anyString())).thenReturn(ContractJson.write(documentFixture()));
        when(validator.validate(any(), any())).thenAnswer(call -> {
            Thread.currentThread().interrupt();
            return passedFixtureProof(call.getArgument(0), call.getArgument(1));
        });
        try {
            assertFailure(() -> pipeline.generate(basisFixture()), 503, "AI_INTERRUPTED");
            verify(validator).validate(eq(documentFixture()), eq(basisFixture()));
        } finally {
            Thread.interrupted();
        }
    }

    private void stubMutatedModel(Consumer<ObjectNode> mutation) {
        var tree = (ObjectNode) json.valueToTree(documentFixture());
        mutation.accept(tree);
        when(model.generate(anyString(), anyString())).thenReturn(json.writeValueAsString(tree));
    }

    private static void assertFailure(ThrowingCallable operation, int status, String code) {
        assertThatThrownBy(operation).isInstanceOfSatisfying(ResumeException.class, error -> {
            assertThat(error.status()).isEqualTo(status);
            assertThat(error.code()).isEqualTo(code);
        });
    }

    private static ProfileSnapshot profileFixture() {
        return new ProfileSnapshot("profile-fixture", "profile-r7", List.of(
            new ProfileSnapshot.Fact("fact-identity", "基本信息", "姓名：林知远；邮箱：lin@example.com；求职意向：前端开发。", true),
            new ProfileSnapshot.Fact("fact-project", "项目经历", "2024-09—2025-06，在校园管理平台项目负责前端开发，进行页面开发与组件整理。", true),
            new ProfileSnapshot.Fact("fact-backend", "项目经历", "参与数据库设计与接口实现，补充接口测试。", true)));
    }

    private static JobTarget frontendTargetFixture() {
        // Vue and 30% exist only in the target; they must never become personal fact evidence.
        return new JobTarget("target-frontend", "target-r3", "前端开发实习生", "JD",
            List.of("负责前端页面开发", "熟悉 Vue"), List.of("能够推进性能提升 30%"));
    }

    private static InputBasis basisFixture() { return InputBasis.copyOf(profileFixture(), frontendTargetFixture()); }

    private static ResumeDocument documentFixture() {
        return new ResumeDocument("resume.v1", "zh-CN",
            new ResumeDocument.Header("林知远", "前端开发", List.of(new ResumeDocument.Contact("邮箱", "lin@example.com", "mailto:lin@example.com"))),
            List.of(new ResumeDocument.Section("section-project", "项目经历", List.of(
                new ResumeDocument.Entry("entry-campus", "校园管理平台", "前端开发", "2024-09—2025-06", List.of(
                    new ResumeDocument.Bullet("负责校园管理平台前端页面开发与组件整理。", List.of("fact-project"), ResumeDocument.Verification.CONFIRMED)))))),
            ResumeDocument.Layout.defaults(), null);
    }

    private static CandidateEnvelope.ValidationEvidence passedFixtureProof(ResumeDocument document, InputBasis basis) {
        return proof(document, basis, CandidateEnvelope.ValidationResult.PASSED, NOW);
    }

    private static CandidateEnvelope.ValidationEvidence proof(ResumeDocument document, InputBasis basis,
            CandidateEnvelope.ValidationResult result, Instant checkedAt) {
        return new CandidateEnvelope.ValidationEvidence(result, ContractDigests.sha256(document),
            ContractDigests.sha256(basis.profile()), ContractDigests.sha256(basis.target()), "fixture-validator-v1", checkedAt);
    }
}
