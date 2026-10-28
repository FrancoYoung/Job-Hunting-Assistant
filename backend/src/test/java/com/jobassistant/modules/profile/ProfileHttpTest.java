package com.jobassistant.modules.profile;

import com.jobassistant.modules.account.api.CurrentUser;
import com.jobassistant.modules.profile.api.PdfOriginal;
import com.jobassistant.modules.profile.service.*;
import com.jobassistant.modules.profile.web.ProfileController;
import com.jobassistant.shared.error.GlobalExceptionHandler;
import jakarta.validation.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.nio.charset.StandardCharsets;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** B HTTP contracts with fixture identity; does not claim to verify A's login/CSRF filters. */
class ProfileHttpTest {
    private ValidatorFactory validation;
    private String owner;
    private MockMvc mvc;
    private PdfOriginalService originals;
    private ProfileService profiles;
    @BeforeEach void setup() {
        owner = "fixture-a"; validation = Validation.buildDefaultValidatorFactory();
        var documents = new ProfileServiceTest.MemoryRepository(); var files = new PdfOriginalServiceTest.MemoryOriginals();
        com.jobassistant.modules.account.api.AccountApi accounts = ProfileTestAccounts.user(() -> owner == null ? null : new CurrentUser(owner, "test", "USER"));
        profiles = new ProfileService(accounts, documents, validation.getValidator(), ProfileTestAccounts.WRITABLE);
        originals = new PdfOriginalService(profiles, files);
        var parser = new PdfImportService();
        var uploads = new PdfUploadService(new StaticListableBeanFactory().getBeanProvider(PdfTextExtractor.class), parser, originals);
        var controller = new ProfileController(profiles, new PreferenceService(profiles), new GuestMigrationService(profiles, documents), parser,
            uploads, originals, new ProfileCleanupService(accounts, documents, files, ProfileTestAccounts.WRITABLE));
        mvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new GlobalExceptionHandler()).build();
    }
    @AfterEach void close() { validation.close(); }
    @Test void missingExtractorReturnsExplicitUnavailableAndDoesNotWrite() throws Exception {
        mvc.perform(post("/api/profile/imports/pdf").contentType(MediaType.APPLICATION_PDF).header("X-Pdf-Filename", "%E8%99%9A%E6%9E%84.pdf")
            .content("%PDF-1.7\nfictional-test-only")).andExpect(status().isNotImplemented()).andExpect(jsonPath("$.code").value("NOT_IMPLEMENTED"));
        mvc.perform(get("/api/profile/originals")).andExpect(jsonPath("$.data").isEmpty());
        mvc.perform(get("/api/profile")).andExpect(jsonPath("$.data.revision").value(0));
    }
    @Test void invalidEmptyAndOversizedBodiesHaveActionableErrors() throws Exception {
        mvc.perform(post("/api/profile/imports/pdf").contentType(MediaType.APPLICATION_PDF).content(new byte[0]))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PDF_EMPTY"));
        mvc.perform(post("/api/profile/imports/pdf").contentType(MediaType.APPLICATION_PDF).content("not a PDF"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PDF_INVALID"));
        mvc.perform(post("/api/profile/imports/pdf").contentType(MediaType.APPLICATION_PDF).content(new byte[PdfTextExtractor.MAX_BYTES + 1]))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PDF_SIZE_LIMIT"));
        mvc.perform(post("/api/profile/imports/pdf").contentType(MediaType.APPLICATION_PDF).header("X-Pdf-Filename", "%broken").content("%PDF-1.7"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("PDF_FILENAME_INVALID"));
    }
    @Test void uploadRequiresTrustedIdentityBeforeReadingItsBody() throws Exception {
        owner = null;
        mvc.perform(post("/api/profile/imports/pdf").contentType(MediaType.APPLICATION_PDF).content("invalid"))
            .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }
    @Test void originalsArePrivateAttachmentsAndDeletingOnePreservesHistoricalFacts() throws Exception {
        profiles.save(ProfileServiceTest.complete(), 0);
        byte[] pdf = "%PDF-1.7\nfixture-original".getBytes(StandardCharsets.US_ASCII);
        PdfOriginal original = originals.store("../../虚构\r\n.pdf", pdf, 1);
        mvc.perform(get("/api/profile/originals/{id}/content", original.importId())).andExpect(status().isOk())
            .andExpect(content().bytes(pdf)).andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(header().string("Content-Disposition", "attachment; filename=resume.pdf"));
        owner = "fixture-b";
        mvc.perform(get("/api/profile/originals/{id}/content", original.importId())).andExpect(status().isNotFound());
        mvc.perform(delete("/api/profile/originals/{id}", original.importId())).andExpect(status().isNotFound());
        owner = "fixture-a";
        mvc.perform(delete("/api/profile/originals/{id}", original.importId())).andExpect(status().isOk());
        mvc.perform(get("/api/profile/confirmed/1")).andExpect(status().isOk()).andExpect(jsonPath("$.data.experiences.length()").value(2));
    }
    @Test void explicitProfileDeletionCleansItsOriginalsAndHistoryTogether() throws Exception {
        profiles.save(ProfileServiceTest.complete(), 0);
        var original = originals.store("fixture.pdf", "%PDF-1.7".getBytes(StandardCharsets.US_ASCII), 1);
        mvc.perform(delete("/api/profile")).andExpect(status().isOk());
        mvc.perform(get("/api/profile/originals/{id}/content", original.importId())).andExpect(status().isNotFound());
        mvc.perform(get("/api/profile/confirmed/1")).andExpect(status().isNotFound());
    }
}
