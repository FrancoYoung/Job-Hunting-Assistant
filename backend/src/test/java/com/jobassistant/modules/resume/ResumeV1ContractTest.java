package com.jobassistant.modules.resume;

import com.jobassistant.modules.resume.api.ResumeSnapshot;
import com.jobassistant.modules.resume.api.v1.*;
import com.jobassistant.modules.profile.api.ProfileSnapshot;
import com.jobassistant.modules.jobs.api.JobTarget;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import static org.assertj.core.api.Assertions.*;

class ResumeV1ContractTest {
    private final ObjectMapper json = new ObjectMapper();
    private final Path examples = Path.of("../docs/modules/resume/p1/examples");

    private <T> T example(String file, Class<T> type) throws Exception {
        return ContractJson.read(Files.readString(examples.resolve(file)), type);
    }
    private SavedResumeRevision saved() throws Exception {
        return example("d-saved-revision.json", SavedResumeRevision.class);
    }
    private ObjectNode candidateJson() throws Exception {
        return (ObjectNode) json.readTree(Files.readString(examples.resolve("e-candidate-ready.json")));
    }
    private void rejects(ObjectNode value, Class<?> type) {
        assertThatThrownBy(() -> ContractJson.read(json.writeValueAsString(value), type)).isInstanceOf(RuntimeException.class);
    }

    @Test void publishedFixturesRoundTripAndHaveMatchingDigests() throws Exception {
        var saved = saved();
        assertThat(ContractJson.read(ContractJson.write(saved), SavedResumeRevision.class)).isEqualTo(saved);
        for (String name : List.of("e-candidate-ready.json", "e-candidate-blocked.json")) {
            var candidate = example(name, CandidateEnvelope.class);
            assertThat(ContractJson.read(ContractJson.write(candidate), CandidateEnvelope.class)).isEqualTo(candidate);
        }
        var request = example("d-confirm-request.json", CandidateEnvelope.ConfirmRequest.class);
        var receipt = example("d-save-receipt.json", CandidateEnvelope.SaveReceipt.class);
        assertThat(request.taskId()).isEqualTo(receipt.taskId());
        assertThat(receipt.contentSha256()).isEqualTo(ContractDigests.sha256(saved.document()));
    }

    @Test void rendererFixturesPassStrictContractAndMatchPythonCanonicalDigests() throws Exception {
        var hashes = json.readTree(Files.readString(examples.resolve("renderer-digests.json")));
        assertThat(hashes.size()).isGreaterThanOrEqualTo(8);
        assertThat(hashes.has("near-capacity.json")).isTrue();
        assertThat(hashes.has("near-overflow.json")).isTrue();
        for (var fixture : hashes.properties()) {
            var document = example(fixture.getKey(), ResumeDocument.class);
            assertThat(ContractDigests.sha256(document)).as(fixture.getKey()).isEqualTo(fixture.getValue().asText());
        }
    }

    @Test void manualResumeWithoutProfileOrTargetRoundTripsWithExplicitNullBasis() throws Exception {
        var manual = example("d-manual-saved-revision.json", SavedResumeRevision.class);
        assertThat(manual.basis()).isNull();
        assertThat(ContractJson.read(ContractJson.write(manual), SavedResumeRevision.class)).isEqualTo(manual);
        var tree = (ObjectNode) json.valueToTree(manual);
        assertThat(tree.has("basis")).isTrue();
        assertThat(tree.get("basis").isNull()).isTrue();
        tree.remove("basis"); rejects(tree, SavedResumeRevision.class);
    }

    @Test void missingBasisCannotBeUsedToClaimFactsOrToConfirmAnAiCandidate() throws Exception {
        var manual = example("d-manual-saved-revision.json", SavedResumeRevision.class);
        var tree = (ObjectNode) json.valueToTree(manual);
        ((ObjectNode) tree.at("/document/sections/0/entries/0/bullets/0")).putArray("factIds").add("unbound-fact");
        rejects(tree, SavedResumeRevision.class);
        tree = (ObjectNode) json.valueToTree(saved());
        tree.putNull("basis"); rejects(tree, SavedResumeRevision.class);
        tree = candidateJson(); tree.putNull("basis"); rejects(tree, CandidateEnvelope.class);
    }

    @Test void completeCurrentProviderSnapshotsCanBeCopiedWithoutMutatingProviders() throws Exception {
        var b = json.treeToValue(json.readTree(Files.readString(examples.resolve("b-confirmed-profile.json"))).get("data"), ProfileSnapshot.class);
        var c = json.treeToValue(json.readTree(Files.readString(examples.resolve("c-job-target.json"))).get("data"), JobTarget.class);
        var basis = InputBasis.copyOf(b, c);
        assertThat(basis).isEqualTo(saved().basis());
        assertThat(basis.profile().facts().getFirst().originalText()).isEqualTo(b.facts().getFirst().originalText());
        assertThatThrownBy(() -> basis.target().coreRequirements().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test void listsAreDefensivelyCopiedAndEntryIdsAreGloballyUnique() throws Exception {
        var source = saved().document();
        var sections = new ArrayList<>(source.sections());
        var copy = new ResumeDocument(source.schemaVersion(), source.language(), source.header(), sections, source.layout(), source.photo());
        sections.clear();
        assertThat(copy.sections()).hasSize(3);
        assertThatThrownBy(() -> copy.sections().clear()).isInstanceOf(UnsupportedOperationException.class);
        var repeated = new ResumeDocument.Section("another-section", "另一模块", source.sections().getFirst().entries());
        assertThatThrownBy(() -> new ResumeDocument(source.schemaVersion(), source.language(), source.header(),
            List.of(source.sections().getFirst(), repeated), source.layout(), null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void noImplicitConfirmationOrUnknownFactReference() throws Exception {
        assertThatThrownBy(() -> new ResumeDocument.Bullet("手动新增事实", List.of(), null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ResumeDocument.Bullet("手动新增事实", List.of(), ResumeDocument.Verification.CONFIRMED))
            .isInstanceOf(IllegalArgumentException.class);
        assertThat(new ResumeDocument.Bullet("手动新增事实", List.of(), ResumeDocument.Verification.MANUAL_UNVERIFIED).verification())
            .isEqualTo(ResumeDocument.Verification.MANUAL_UNVERIFIED);
        var tree = (ObjectNode) json.valueToTree(saved());
        ((ObjectNode) tree.at("/document/sections/0/entries/0/bullets/0")).putArray("factIds").add("missing-fact");
        rejects(tree, SavedResumeRevision.class);
        tree = (ObjectNode) json.valueToTree(saved());
        ((ObjectNode) tree.at("/basis/profile/facts/0")).put("confirmed", false);
        rejects(tree, SavedResumeRevision.class);
    }

    @Test void readyCandidateRequiresExplicitSuccessfulValidationEvenWhenConflictsAreEmpty() throws Exception {
        for (String result : List.of("REJECTED", "UNAVAILABLE")) {
            var tree = candidateJson(); ((ObjectNode) tree.get("validation")).put("result", result);
            rejects(tree, CandidateEnvelope.class);
        }
        var tree = candidateJson(); tree.remove("validation"); rejects(tree, CandidateEnvelope.class);
        tree = candidateJson(); tree.putArray("conflicts").add("未解决事实冲突"); rejects(tree, CandidateEnvelope.class);
    }

    @Test void candidateContentAndBothBasisSnapshotsAreBoundToValidation() throws Exception {
        for (String field : List.of("contentSha256", "profileSha256", "targetSha256")) {
            var tree = candidateJson(); ((ObjectNode) tree.get("validation")).put(field, "0".repeat(64));
            rejects(tree, CandidateEnvelope.class);
        }
        var tree = candidateJson(); ((ObjectNode) tree.at("/candidateDocument/header")).put("name", "另一姓名");
        rejects(tree, CandidateEnvelope.class);
        tree = candidateJson(); ((ObjectNode) tree.at("/basis/target")).put("revision", "new-revision");
        rejects(tree, CandidateEnvelope.class);
    }

    @Test void unverifiedManualTextCannotBePromotedByOnlyChangingValidationFlag() throws Exception {
        var valid = example("e-candidate-ready.json", CandidateEnvelope.class);
        var tree = (ObjectNode) json.valueToTree(valid.candidateDocument());
        ((ObjectNode) tree.at("/sections/0/entries/0/bullets/0")).put("verification", "MANUAL_UNVERIFIED");
        var document = json.treeToValue(tree, ResumeDocument.class);
        var hash = ContractDigests.sha256(document);
        var proof = new CandidateEnvelope.ValidationEvidence(CandidateEnvelope.ValidationResult.PASSED, hash,
            valid.validation().profileSha256(), valid.validation().targetSha256(), "fixture-v1", valid.validation().checkedAt());
        assertThatThrownBy(() -> new CandidateEnvelope(valid.taskId(), valid.ownerUserId(), valid.resumeId(),
            valid.baseVersionId(), valid.baseRevision(), document, valid.basis(), hash, proof,
            CandidateEnvelope.Status.READY, List.of(), valid.expiresAt())).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void wrongSchemaMissingRequiredValuesAndOutOfRangeLayoutAreRejected() throws Exception {
        var original = saved().document();
        var tree = (ObjectNode) json.valueToTree(original); tree.put("language", "en"); rejects(tree, ResumeDocument.class);
        tree = (ObjectNode) json.valueToTree(original); tree.remove("header"); rejects(tree, ResumeDocument.class);
        tree = (ObjectNode) json.valueToTree(original); tree.putArray("sections"); rejects(tree, ResumeDocument.class);
        assertThatThrownBy(() -> new ResumeDocument.Layout("classic-cn-a4-v1", 9, 16, 1.15, 6)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ResumeDocument.Layout("classic-cn-a4-v1", 10.5, 15, 1.15, 6)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ResumeDocument.Layout("classic-cn-a4-v1", Double.NaN, 16, 1.15, 6)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void boundedPlainTextAllowsLatexCharactersButRejectsInvisibleControlAttacks() {
        assertThat(new ResumeDocument.Bullet("% & _ # { } \\input{secret} 中文\nTab\tText", List.of(), ResumeDocument.Verification.MANUAL_UNVERIFIED).text())
            .contains("\\input"); // The renderer must escape this text; the contract does not interpret it as TeX.
        for (String text : List.of("\u0000", "a\u202Eb", "a\u2066b", "a\u200Bb", "a\uD800b", "x".repeat(1201))) {
            assertThatThrownBy(() -> new ResumeDocument.Bullet(text, List.of(), ResumeDocument.Verification.MANUAL_UNVERIFIED))
                .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test void linksAndPhotosCannotSupplyFilesystemPathsOrUnsupportedInputs() {
        for (String url : List.of("file:///etc/passwd", "http://example.com", "https://user:pass@example.com", "https://example.com/{x}",
                "https://example.com/\\input", "https://example.com/中文", "mailto:a@example.com?subject=x", "mailto:a?b@example.com",
                "mailto:a@example.com?", "https://example.com/\n", "https://example.com:65536/")) {
            assertThatThrownBy(() -> new ResumeDocument.Contact("链接", "示例", url)).isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(new ResumeDocument.Contact("链接", "示例", "https://example.com/a?b=1&c=2#section").url()).startsWith("https:");
        assertThatThrownBy(() -> new ResumeDocument.Photo("../escape", "0".repeat(64), "image/png", 100, 100)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ResumeDocument.Photo("photo-01", "0".repeat(64), "image/jpeg", 100, 100)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ResumeDocument.Photo("photo-01", "0".repeat(64), "image/png", 4096, 100)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void nonBreakingUnicodeSpacesCannotPretendToBeRequiredText() {
        for (String whitespace : List.of("\u00A0", "\u2007\u202F", " \t\n\u00A0\u202F")) {
            assertThatThrownBy(() -> new ResumeDocument.Header(whitespace, "求职意向", List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(new ResumeDocument.Header("林\u00A0知远", "求职意向", List.of()).name()).isEqualTo("林\u00A0知远");
        assertThat(new ResumeDocument.Contact("邮箱", "a@example.com", "mailto:a@example.com").url())
            .isEqualTo("mailto:a@example.com");
    }

    @Test void canonicalDigestDoesNotDependOnKeyOrderOrNumericTrailingZeros() {
        var first = json.readTree("{\"b\":16.0,\"a\":\"中文\",\"c\":[1,2]}");
        var second = json.readTree("{\"c\":[1.0,2.00],\"a\":\"中文\",\"b\":16}");
        assertThat(ContractDigests.sha256(first)).isEqualTo(ContractDigests.sha256(second));
        assertThat(ContractDigests.sha256(first)).isNotEqualTo(ContractDigests.sha256(json.readTree("{\"b\":16,\"a\":\"中文\",\"c\":[2,1]}")));
    }

    @Test void strictBoundaryRequiresExplicitNullableFieldsAndRejectsUnknownProperties() throws Exception {
        var document = (ObjectNode) json.valueToTree(saved().document());
        document.remove("photo"); rejects(document, ResumeDocument.class);
        document = (ObjectNode) json.valueToTree(saved().document());
        ((ObjectNode) document.at("/header/contacts/0")).remove("url"); rejects(document, ResumeDocument.class);
        document = (ObjectNode) json.valueToTree(saved().document());
        ((ObjectNode) document.at("/sections/0/entries/0")).remove("period"); rejects(document, ResumeDocument.class);
        document = (ObjectNode) json.valueToTree(saved().document());
        document.put("validated", true); rejects(document, ResumeDocument.class);
        assertThatThrownBy(() -> ContractJson.read("{\"taskId\":\"one\",\"taskId\":\"two\"}", CandidateEnvelope.ConfirmRequest.class))
            .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> ContractJson.read("{\"taskId\":\"one\"} {}", CandidateEnvelope.ConfirmRequest.class))
            .isInstanceOf(RuntimeException.class);
    }

    @Test void strictBoundaryRejectsStringNumbersAndNumericEnums() throws Exception {
        var document = (ObjectNode) json.valueToTree(saved().document());
        ((ObjectNode) document.at("/layout")).put("fontSizePt", "10.5"); rejects(document, ResumeDocument.class);
        document = (ObjectNode) json.valueToTree(saved().document());
        ((ObjectNode) document.at("/sections/0/entries/0/bullets/0")).put("verification", 0); rejects(document, ResumeDocument.class);
        document = (ObjectNode) json.valueToTree(saved().document());
        ((ObjectNode) document.at("/header")).put("name", 42); rejects(document, ResumeDocument.class);
    }

    @Test void legacySnapshotWireShapeRemainsUnchanged() {
        var legacy = new ResumeSnapshot("resume-1", "version-1", "r1", "zh-CN", "target-1", "tr1", "pr1",
            List.of(new ResumeSnapshot.Section("education", "教育", "旧段落结构", List.of("fact-1"))));
        var tree = json.valueToTree(legacy);
        assertThat(tree.get("sections").get(0).get("content").asText()).isEqualTo("旧段落结构");
        assertThat(tree.has("document")).isFalse();
        assertThat(json.treeToValue(tree, ResumeSnapshot.class)).isEqualTo(legacy);
    }
}
