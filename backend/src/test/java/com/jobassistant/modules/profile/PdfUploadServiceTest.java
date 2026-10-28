package com.jobassistant.modules.profile;

import com.jobassistant.modules.account.api.CurrentUser;
import com.jobassistant.modules.profile.api.ProfileDocument;
import com.jobassistant.modules.profile.service.*;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import java.nio.charset.StandardCharsets;
import java.util.List;
import static org.assertj.core.api.Assertions.*;

class PdfUploadServiceTest {
    private static final byte[] PDF = "%PDF-1.7\nfictional-test-only".getBytes(StandardCharsets.US_ASCII);
    @Test void successfulExtractionKeepsOriginalSeparateFromUnconfirmedCandidates() {
        try (var validation = Validation.buildDefaultValidatorFactory()) {
            var profiles = new ProfileService(ProfileTestAccounts.user(() -> new CurrentUser("account-a", "test", "USER")), new ProfileServiceTest.MemoryRepository(), validation.getValidator(), ProfileTestAccounts.WRITABLE);
            var originalRepo = new PdfOriginalServiceTest.MemoryOriginals();
            var originals = new PdfOriginalService(profiles, originalRepo);
            var beans = new StaticListableBeanFactory();
            beans.addBean("extractor", (PdfTextExtractor) content -> new PdfTextExtractor.Extraction(1, "课程项目\n选课系统\n负责前端页面。", false, List.of()));
            var result = new PdfUploadService(beans.getBeanProvider(PdfTextExtractor.class), new PdfImportService(), originals).upload("fictional.pdf", PDF);
            assertThat(profiles.read().revision()).isZero();
            assertThat(result.preview().experiences()).hasSize(1).allMatch(e -> !e.confirmed());
            var source = result.preview().experiences().getFirst().source();
            assertThat(source.origin()).isEqualTo(ProfileDocument.Origin.PDF_IMPORT);
            assertThat(source.importId()).isEqualTo(result.original().importId());
            originals.delete(result.original().importId());
            assertThat(result.preview().experiences()).hasSize(1);
        }
    }
    @Test void malformedAndOversizedFilesAreRejectedBeforeExtraction() {
        assertThatThrownBy(() -> PdfUploadService.validateBytes(new byte[0])).hasMessageContaining("为空");
        assertThatThrownBy(() -> PdfUploadService.validateBytes("not PDF".getBytes(StandardCharsets.US_ASCII))).hasMessageContaining("有效 PDF");
        assertThatThrownBy(() -> PdfUploadService.validateBytes(new byte[PdfTextExtractor.MAX_BYTES + 1])).hasMessageContaining("10 MiB");
    }
    @Test void partialExtractionRetainsTextAndNoHeadingDoesNotInventFacts() {
        try (var validation = Validation.buildDefaultValidatorFactory()) {
            var profiles = new ProfileService(ProfileTestAccounts.user(() -> new CurrentUser("account-a", "test", "USER")), new ProfileServiceTest.MemoryRepository(), validation.getValidator(), ProfileTestAccounts.WRITABLE);
            var beans = new StaticListableBeanFactory();
            beans.addBean("extractor", (PdfTextExtractor) content -> new PdfTextExtractor.Extraction(2, "负责前端页面。", true, List.of("第 2 页无法提取，已保留第 1 页文字。")));
            var originals = new PdfOriginalService(profiles, new PdfOriginalServiceTest.MemoryOriginals());
            var result = new PdfUploadService(beans.getBeanProvider(PdfTextExtractor.class), new PdfImportService(), originals).upload("partial.pdf", PDF);
            assertThat(result.partial()).isTrue();
            assertThat(result.text()).isEqualTo("负责前端页面。");
            assertThat(result.preview().experiences()).isEmpty();
            assertThat(result.warnings()).hasSize(1);
        }
    }
    @Test void scanAndPageLimitFailuresDoNotPersistOriginalsOrModifyTheProfile() {
        try (var validation = Validation.buildDefaultValidatorFactory()) {
            var profiles = new ProfileService(ProfileTestAccounts.user(() -> new CurrentUser("account-a", "test", "USER")), new ProfileServiceTest.MemoryRepository(), validation.getValidator(), ProfileTestAccounts.WRITABLE);
            var originals = new PdfOriginalService(profiles, new PdfOriginalServiceTest.MemoryOriginals());
            for (var extraction : List.of(new PdfTextExtractor.Extraction(1, "", false, List.of()),
                    new PdfTextExtractor.Extraction(21, "课程项目\n虚构项目", false, List.of()))) {
                var beans = new StaticListableBeanFactory();
                beans.addBean("extractor", (PdfTextExtractor) content -> extraction);
                var upload = new PdfUploadService(beans.getBeanProvider(PdfTextExtractor.class), new PdfImportService(), originals);
                assertThatThrownBy(() -> upload.upload("fixture.pdf", PDF)).isInstanceOf(ProfileException.class);
                assertThat(originals.list()).isEmpty();
                assertThat(profiles.read().revision()).isZero();
            }
        }
    }
}
