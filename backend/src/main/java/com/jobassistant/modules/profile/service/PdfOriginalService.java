package com.jobassistant.modules.profile.service;

import com.jobassistant.modules.profile.api.PdfOriginal;
import com.jobassistant.modules.profile.api.ProfileOwner;
import org.springframework.beans.factory.annotation.Autowired;
import com.jobassistant.modules.profile.repository.PdfOriginalRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PdfOriginalService {
    private final ProfileService profiles;
    private final PdfOriginalRepository originals;
    private final ProfileFileAccess access;
    @Autowired
    public PdfOriginalService(ProfileService profiles, PdfOriginalRepository originals, ProfileFileAccess access) {
        this.profiles = profiles; this.originals = originals; this.access = access;
    }
    /** Unit-test constructor for USER-only fixtures; production always injects ProfileFileAccess. */
    public PdfOriginalService(ProfileService profiles, PdfOriginalRepository originals) { this(profiles, originals, null); }
    private ProfileOwner owner(boolean write) {
        return access == null ? ProfileOwner.user(write ? profiles.requireWritableOwner() : profiles.ownerId()) : access.owner(write);
    }
    public void requireCurrentOwner() { owner(false); }
    @Transactional
    public PdfOriginal store(String fileName, byte[] content, int pages) {
        if (content == null || content.length == 0 || content.length > PdfTextExtractor.MAX_BYTES || pages < 1 || pages > PdfTextExtractor.MAX_PAGES)
            throw new ProfileException(HttpStatus.BAD_REQUEST, "PDF_ORIGINAL_INVALID", "PDF 大小或页数无效。");
        String safeName = fileName == null ? "resume.pdf" : fileName.replace('\\', '/');
        safeName = safeName.substring(safeName.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}]", "").strip();
        if (safeName.isEmpty()) safeName = "resume.pdf";
        if (safeName.length() > 200) safeName = safeName.substring(0, 200);
        var original = new PdfOriginal(UUID.randomUUID().toString(), safeName, content.length, pages, Instant.now());
        originals.store(owner(true), original, content);
        return original;
    }
    public List<PdfOriginal> list() { return originals.list(owner(false)); }
    public byte[] read(String importId) {
        return originals.read(owner(false), importId).orElseThrow(this::missing);
    }
    @Transactional
    public void delete(String importId) { if (!originals.delete(owner(true), importId)) throw missing(); }
    @Transactional
    public void deleteOwnOriginals() { originals.deleteAll(owner(true)); }
    private ProfileException missing() { return new ProfileException(HttpStatus.NOT_FOUND, "PDF_ORIGINAL_NOT_FOUND", "原文件不存在或无权访问。"); }
}
