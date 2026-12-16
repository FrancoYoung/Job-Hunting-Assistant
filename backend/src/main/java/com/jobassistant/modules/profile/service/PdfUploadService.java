package com.jobassistant.modules.profile.service;

import com.jobassistant.modules.profile.api.*;
import com.jobassistant.shared.error.ModuleNotReadyException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

@Service
public class PdfUploadService {
    private final ObjectProvider<PdfTextExtractor> extractors;
    private final PdfImportService parser;
    private final PdfOriginalService originals;
    public PdfUploadService(ObjectProvider<PdfTextExtractor> extractors, PdfImportService parser, PdfOriginalService originals) {
        this.extractors = extractors; this.parser = parser; this.originals = originals;
    }
    public static void validateBytes(byte[] content) {
        if (content == null || content.length == 0) throw invalid("PDF_EMPTY", "PDF 文件为空，请选择有效文件或手工填写。");
        if (content.length > PdfTextExtractor.MAX_BYTES) throw invalid("PDF_SIZE_LIMIT", "PDF 超过 10 MiB，请压缩文件或手工填写。");
        if (content.length < 5 || !new String(content, 0, 5, StandardCharsets.US_ASCII).equals("%PDF-"))
            throw invalid("PDF_INVALID", "文件不是有效 PDF，请重新选择或手工填写。");
    }
    public PdfImportResult upload(String fileName, byte[] content) {
        return upload(fileName, content, false);
    }
    public PdfImportResult upload(String fileName, byte[] content, boolean useAi) {
        validateBytes(content);
        var extractor = extractors.getIfAvailable();
        if (extractor == null) throw new ModuleNotReadyException("profile PDF extractor");
        var extraction = extractor.extract(content);
        if (extraction.pageCount() > PdfTextExtractor.MAX_PAGES) throw invalid("PDF_PAGE_LIMIT", "PDF 超过 20 页，请拆分文件或手工填写。");
        if (extraction.pageCount() < 1 || extraction.text() == null) throw invalid("PDF_INVALID", "PDF 无有效页面或无法读取，请手工填写。");
        if (extraction.text().isBlank()) throw invalid("PDF_SCANNED", "未提取到文字，文件可能为扫描件，请手工填写。");
        var warnings = new ArrayList<>(extraction.warnings());
        boolean partial = extraction.partial();
        String text = extraction.text();
        if (text.length() > 30000) {
            text = text.substring(0, 30000);
            warnings.add("提取文字超过 30000 字，仅保留前 30000 字供核对，其余内容请手工补充。"); partial = true;
        }
        ImportPreview preview;
        try { preview = parser.previewText(text, useAi); }
        catch (ProfileException error) {
            // Retain extracted text even when candidate parsing cannot produce a safe section.
            preview = new ImportPreview(ProfileDocument.empty().basics(), List.of(), List.of("文字已提取，但未能分段，请从原文手工补充。"));
            warnings.add(error.getMessage()); partial = true;
        }
        var original = originals.store(fileName, content, extraction.pageCount());
        var entries = preview.experiences().stream().map(e -> new ProfileDocument.Experience(e.factId(), e.module(), e.customModule(),
            e.title(), e.organization(), e.startDate(), e.endDate(), e.originalText(), false, e.mastery(),
            new ProfileDocument.Source(ProfileDocument.Origin.PDF_IMPORT, e.source().excerpt(), original.importId()))).toList();
        return new PdfImportResult(original, text, new ImportPreview(preview.basics(), entries, preview.warnings(), preview.unassigned(), preview.method()), partial, warnings);
    }
    private static ProfileException invalid(String code, String message) { return new ProfileException(HttpStatus.BAD_REQUEST, code, message); }
}
