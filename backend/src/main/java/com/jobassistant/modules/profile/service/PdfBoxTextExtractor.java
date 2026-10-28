package com.jobassistant.modules.profile.service;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.http.HttpStatus;
import java.io.IOException;
import java.io.Writer;
import java.util.ArrayList;

/** Real PDFBox 3 extraction: no scripts, attachment processing or OCR. */
public class PdfBoxTextExtractor implements PdfTextExtractor {
    public static final int MAX_TEXT_CHARS = 30000;

    @Override public Extraction extract(byte[] content) {
        PdfUploadService.validateBytes(content);
        try (PDDocument document = Loader.loadPDF(content)) {
            if (document.isEncrypted())
                throw invalid("PDF_ENCRYPTED", "暂不支持加密 PDF，请另存未加密文件或手工填写。");
            int pages = document.getNumberOfPages();
            if (pages < 1) throw invalid("PDF_INVALID", "PDF 没有有效页面，请重新选择或手工填写。");
            if (pages > MAX_PAGES) throw invalid("PDF_PAGE_LIMIT", "PDF 超过 20 页，请拆分文件或手工填写。");
            var output = new LimitedText();
            var warnings = new ArrayList<String>();
            boolean partial = false;
            boolean failedPage = false;
            for (int page = 1; page <= pages; page++) {
                if (Thread.currentThread().isInterrupted()) {
                    if (output.text().isBlank()) throw invalid("PDF_CANCELLED", "PDF 提取已中断，请重试或手工填写。");
                    warnings.add("提取已中断，已保留此前页面的文字，请手工补充。"); partial = true; break;
                }
                int before = output.length();
                try {
                    writePage(document, page, output);
                    if (output.textFrom(before).isBlank()) {
                        warnings.add("第 " + page + " 页未提取到文字，可能为空白页或扫描页，请对照原件核对。");
                        partial = true;
                    }
                } catch (TextLimitReached limit) {
                    warnings.add("提取文字超过 30000 字，已保留前 30000 字，其余内容请手工补充。"); partial = true; break;
                } catch (IOException | RuntimeException unreadable) {
                    warnings.add("第 " + page + " 页无法完整提取，其他页面文字已保留，请对照原件补充。");
                    partial = true; failedPage = true;
                }
            }
            if (output.text().isBlank()) {
                if (failedPage) throw invalid("PDF_INVALID", "PDF 页面无法读取，请重新导出文件或手工填写。");
                throw invalid("PDF_SCANNED", "未提取到文字，文件可能为扫描件，请手工填写。");
            }
            return new Extraction(pages, output.text(), partial, warnings);
        } catch (ProfileException error) { throw error; }
        catch (InvalidPasswordException encrypted) { throw invalid("PDF_ENCRYPTED", "暂不支持加密 PDF，请另存未加密文件或手工填写。"); }
        catch (IOException | RuntimeException unreadable) { throw invalid("PDF_INVALID", "PDF 已损坏或无法读取，请重新导出文件或手工填写。"); }
    }

    /** Page boundary permits deterministic I/O failure tests while using real PDF loading. */
    protected void writePage(PDDocument document, int page, Writer output) throws IOException {
        var stripper = new PDFTextStripper();
        stripper.setStartPage(page); stripper.setEndPage(page);
        stripper.setSortByPosition(true); stripper.setLineSeparator("\n"); stripper.setPageEnd("\n");
        stripper.writeText(document, output);
    }

    private static ProfileException invalid(String code, String message) { return new ProfileException(HttpStatus.BAD_REQUEST, code, message); }
    private static final class TextLimitReached extends IOException {}
    private static final class LimitedText extends Writer {
        private final StringBuilder content = new StringBuilder();
        @Override public void write(char[] chars, int offset, int length) throws IOException {
            int remaining = MAX_TEXT_CHARS - content.length();
            content.append(chars, offset, Math.min(remaining, length));
            if (length > remaining) throw new TextLimitReached();
        }
        @Override public void flush() {}
        @Override public void close() {}
        int length() { return content.length(); }
        String textFrom(int offset) { return content.substring(offset); }
        String text() {
            int length = content.length();
            // An output boundary must not split a UTF-16 surrogate pair.
            if (length > 0 && Character.isHighSurrogate(content.charAt(length - 1))) length--;
            return content.substring(0, length);
        }
    }
}
