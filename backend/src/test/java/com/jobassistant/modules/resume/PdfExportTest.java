package com.jobassistant.modules.resume;

import com.jobassistant.modules.resume.api.*;
import com.jobassistant.modules.resume.api.ResumeModels.*;
import com.jobassistant.modules.resume.service.*;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class PdfExportTest {
    @Test void allTemplatesKeepChineseTextAndPaginateLongEntries() throws Exception {
        String font = System.getProperty("resume.qa.font", "C:/Windows/Fonts/simhei.ttf");
        Assumptions.assumeTrue(Files.isRegularFile(Path.of(font)), "Set -Dresume.qa.font to an embeddable Chinese TTF font for Chinese PDF verification");
        String destination = System.getProperty("resume.qa.directory", "");
        for (String template : ResumeRules.TEMPLATES.stream().sorted().toList()) {
            var sections = List.of(new ResumeSnapshot.Section("s1", "课程开发项目", "负责页面开发、接口联调和错误处理。\n".repeat(75) + "项目经历结尾标识", List.of("f1"), "PROJECT", "虚构课程组", "2025-01", "2025-06"),
                    new ResumeSnapshot.Section("s2", "专业技能", "已确认的 Java 与 SQL 基础。\n".repeat(15) + "技能结尾标识", List.of("f2"), "SKILL", "", "", ""));
            var snapshot = new ResumeSnapshot("r", "v", "rev", "zh-CN", "", "", "1", sections);
            var version = new Version("v", "虚构验收", Instant.EPOCH, snapshot, new Contact("测试同学", "", "fictional@example.test", "上海"), new Design(template, 1, "#24594b", 11, 1.6, 18), null);
            var rendered = new PdfExportService(font).renderWithInfo(version);
            byte[] bytes = rendered.bytes();
            try (var document = Loader.loadPDF(bytes)) {
                assertThat(rendered.pageCount()).isEqualTo(document.getNumberOfPages());
                assertThat(rendered.lastPageLines()).isPositive();
                assertThat(document.getNumberOfPages()).isBetween(2, 6);
                if (ResumeRules.layout(template).equals("sidebar")) {
                    assertThat(document.getNumberOfPages()).as(template + " should not orphan the final project line").isEqualTo(2);
                }
                String text = new PDFTextStripper().getText(document);
                assertThat(text.lines().map(String::strip).toList()).doesNotContain("。", "、", "，");
                assertThat(text).contains("测试同学", "课程开发项目", "项目经历结尾标识", "技能结尾标识", "fictional@example.test");
                if (!destination.isBlank()) {
                    var directory = Path.of(destination); Files.createDirectories(directory); Files.write(directory.resolve(template + ".pdf"), bytes);
                    var renderer = new PDFRenderer(document);
                    for (int p = 0; p < document.getNumberOfPages(); p++) javax.imageio.ImageIO.write(renderer.renderImageWithDPI(p, 96), "png", directory.resolve(template + "-" + (p + 1) + ".png").toFile());
                }
            }
        }
    }
    @Test void photoTemplatesEmbedOnlyTheSelectedRasterOnTheFirstPage() throws Exception {
        String font = System.getProperty("resume.qa.font", "C:/Windows/Fonts/simhei.ttf");
        Assumptions.assumeTrue(Files.isRegularFile(Path.of(font)));
        String destination = System.getProperty("resume.qa.directory", "");
        for (String template : ResumeRules.TEMPLATES.stream().filter(ResumeRules::photoTemplate).sorted().toList()) {
            var photo = ResumePhotoTest.fixture(template.equals("sidebar-photo") ? 35 : 25, template.equals("sidebar-photo") ? 49 : 35);
            var snapshot = new ResumeSnapshot("r", "v", "rev", "zh-CN", "", "", "1", List.of(new ResumeSnapshot.Section("s1", "虚构课程开发项目", "负责页面开发与接口联调。\n".repeat(75) + "照片版结尾标识", List.of("f1"), "PROJECT", "验收用虚构资料", "2025-01", "2025-06")));
            var version = new Version("v", "照片验收", Instant.EPOCH, snapshot, new Contact("测试同学", "", "qa@example.invalid", "杭州"), new Design(template, 1, "#24594b", 11, 1.6, 18, photo), null);
            var bytes = new PdfExportService(font).render(version);
            try (var document = Loader.loadPDF(bytes)) {
                assertThat(new PDFTextStripper().getText(document)).contains("测试同学", "照片版结尾标识");
                assertThat(document.getNumberOfPages()).isGreaterThan(1);
                int photos = 0;
                for (int p = 0; p < document.getNumberOfPages(); p++) for (var name : document.getPage(p).getResources().getXObjectNames()) {
                    if (document.getPage(p).getResources().getXObject(name) instanceof org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject image) {
                        photos++; assertThat(p).isZero(); assertThat(image.getWidth()).isEqualTo(ResumePhotoRules.pixels(photo.widthMm())); assertThat(image.getHeight()).isEqualTo(ResumePhotoRules.pixels(photo.heightMm()));
                    }
                }
                assertThat(photos).isEqualTo(1);
                if (!destination.isBlank()) {
                    var directory = Path.of(destination); Files.createDirectories(directory); Files.write(directory.resolve(template + "-with-photo.pdf"), bytes);
                    javax.imageio.ImageIO.write(new PDFRenderer(document).renderImageWithDPI(0, 110), "png", directory.resolve(template + "-with-photo.png").toFile());
                    Files.write(directory.resolve("upload-fixture.jpg"), java.util.Base64.getDecoder().decode(photo.dataUrl().substring("data:image/jpeg;base64,".length())));
                }
            }
        }
    }
    @Test void trailingLineBreaksNeverCreateFooterOnlyPages() throws Exception {
        var snapshot = new ResumeSnapshot("r", "v", "rev", "en", "", "", "1",
                List.of(new ResumeSnapshot.Section("s", "Title", "Final body line" + "\n".repeat(200), List.of("f"))));
        var version = new Version("v", "test", Instant.EPOCH, snapshot, new Contact("Student", "", "", ""),
                new Design("english", 1, "#24594b", 11, 1.6, 18), null);
        var rendered = new PdfExportService("").renderWithInfo(version);
        assertThat(rendered.pageCount()).isOne();
        assertThat(rendered.lastPageLines()).isEqualTo(4);
        try (var document = Loader.loadPDF(rendered.bytes())) {
            assertThat(new PDFTextStripper().getText(document)).contains("Final body line");
        }
    }
    @Test void invalidDesignCannotBeExportedAsAFakeSuccess() {
        // Portable invalid-design check runs even when this host has no CJK font.
        var s = new ResumeSnapshot("r", "v", "rev", "zh-CN", "", "", "1", List.of(new ResumeSnapshot.Section("s1", "项目", "负责开发", List.of("f1"))));
        var v = new Version("v", "测试", Instant.EPOCH, s, new Contact("测试", "", "", ""), new Design("unknown", 1, "#24594b", 11, 1.6, 18), null);
        assertThatThrownBy(() -> new PdfExportService("").render(v)).isInstanceOf(ResumeException.class);
    }
    @Test void exportsCleanlyWithEmojiSpecialPunctuationAndGroupedSections() throws Exception {
        String font = System.getProperty("resume.qa.font", "C:/Windows/Fonts/simhei.ttf");
        Assumptions.assumeTrue(Files.isRegularFile(Path.of(font)));
        var sections = List.of(
            new ResumeSnapshot.Section("s1", "项目一", "• 负责 Spring Boot 接口开发 ✓\n🚀 性能优化 40%", List.of("f1"), "PROJECT", "示例团队", "2025-01", "2025-06"),
            new ResumeSnapshot.Section("s2", "项目二", "Implemented RESTful microservices architecture with high availability.", List.of("f2"), "PROJECT", "实验室", "2025-07", "2026-01")
        );
        var snapshot = new ResumeSnapshot("r", "v", "rev", "zh-CN", "", "", "1", sections);
        var version = new Version("v", "分组导出", Instant.EPOCH, snapshot, new Contact("测试同学", "13800138000", "test@university.edu.cn", "杭州"), new Design("minimal", 1, "#1c51c9", 11, 1.5, 16), null);
        byte[] bytes = new PdfExportService(font).render(version);
        try (var document = Loader.loadPDF(bytes)) {
            String text = new PDFTextStripper().getText(document);
            assertThat(text).contains("项目经历", "项目一", "项目二", "Spring Boot", "microservices");
        }
    }
}
