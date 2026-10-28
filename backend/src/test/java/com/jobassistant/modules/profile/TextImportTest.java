package com.jobassistant.modules.profile;

import com.jobassistant.modules.profile.api.ProfileDocument;
import com.jobassistant.modules.profile.service.PdfImportService;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;

class TextImportTest {
    private final PdfImportService imports = new PdfImportService();
    @Test void sharedFrontendBackendCorpusPreservesBlankAndAmbiguousFields() throws Exception {
        var path = Path.of("..", "docs/modules/profile/text-import-cases.json");
        if (!Files.exists(path)) path = Path.of("docs/modules/profile/text-import-cases.json");
        var json = JsonMapper.builder().build();
        for (var sample : json.readTree(Files.readString(path, StandardCharsets.UTF_8))) {
            var preview = imports.previewText(sample.get("text").asString());
            assertThat((tools.jackson.databind.JsonNode) json.valueToTree(preview.basics())).as(sample.get("name").asString()).isEqualTo(sample.get("basics"));
            assertThat((tools.jackson.databind.JsonNode) json.valueToTree(preview.experiences().stream().map(e -> e.module().name()).toList())).isEqualTo(sample.get("modules"));
            assertThat((tools.jackson.databind.JsonNode) json.valueToTree(preview.experiences().stream().map(ProfileDocument.Experience::originalText).toList())).isEqualTo(sample.get("originals"));
            assertThat(preview.warnings()).hasSize(sample.get("warnings").asInt());
            assertThat(preview.experiences()).allMatch(e -> !e.confirmed() && e.source().excerpt().equals(e.originalText()));
        }
    }
    @Test void labelledFactsAndRawSectionsAreExtractedWithoutTechnologyGuesses() {
        var result = imports.previewText("姓名：虚构同学\n邮箱：student@example.invalid\n教育背景\n示例大学 软件工程本科\n课程项目\n课程选课系统\n负责前端页面。\n");
        assertThat(result.basics().name()).isEqualTo("虚构同学");
        assertThat(result.basics().phone()).isEmpty();
        assertThat(result.experiences()).hasSize(2).allMatch(e -> !e.confirmed());
        var project = result.experiences().getLast();
        assertThat(project.module()).isEqualTo(ProfileDocument.Module.PROJECT);
        assertThat(project.originalText()).isEqualTo("课程选课系统\n负责前端页面。");
        assertThat(project.source().excerpt()).isEqualTo(project.originalText());
        assertThat(project.organization()).isEmpty();
        assertThat(project.mastery()).isEqualTo(ProfileDocument.Mastery.UNSPECIFIED);
    }
    @Test void unlabelledNamesAndMissingSectionsRemainEmptyWithWarning() {
        var result = imports.previewText("虚构同学\n负责前端页面");
        assertThat(result.basics().name()).isEmpty();
        assertThat(result.experiences()).isEmpty();
        assertThat(result.warnings()).hasSize(2);
    }
    @Test void oversizedAndEmptyInputFailBeforeAnyPersistence() {
        assertThatThrownBy(() -> imports.previewText(" ")).hasMessageContaining("30000");
        assertThatThrownBy(() -> imports.previewText("a".repeat(30001))).hasMessageContaining("30000");
        assertThatThrownBy(() -> imports.previewText("课程项目\n" + "a".repeat(10001))).hasMessageContaining("10000");
    }
}
