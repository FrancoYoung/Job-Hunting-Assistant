package com.jobassistant.modules.resume.service;

import com.jobassistant.modules.resume.api.ResumeModels.*;
import com.jobassistant.modules.resume.api.ResumeSnapshot;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.apache.fontbox.ttf.TrueTypeCollection;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.*;
import org.apache.pdfbox.pdmodel.graphics.image.JPEGFactory;
import java.awt.Color;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Text PDF using the existing PDFBox dependency. Fonts stay on the deployment host. */
@Service
public class PdfExportService {
    private final String configuredFont;
    public PdfExportService(@Value("${resume.pdf.font:${RESUME_PDF_FONT:}}") String font) { configuredFont = font; }
    public record RenderedPdf(byte[] bytes, int pageCount, int lastPageLines) {}
    public byte[] render(Version version) { return renderWithInfo(version).bytes(); }
    public RenderedPdf renderWithInfo(Version version) {
        ResumeRules.snapshot(version.snapshot()); var design = ResumeRules.design(version.design()); ResumeRules.contact(version.contact());
        try (var doc = new PDDocument(); var output = new ByteArrayOutputStream()) {
            PDFont font = font(doc, version);
            var c = version.contact(); boolean english = version.snapshot().language().equals("en");
            var color = Color.decode(design.color()); float margin = design.margin() * 72f / 25.4f;
            float width = PDRectangle.A4.getWidth() - margin * 2;
            String layout = ResumeRules.layout(design.templateId());
            boolean sidebar = layout.equals("sidebar"), photoTemplate = ResumeRules.photoTemplate(design.templateId());
            float photoWidth = (design.photo() == null ? 25 : design.photo().widthMm()) * 72f / 25.4f;
            float photoHeight = (design.photo() == null ? 35 : design.photo().heightMm()) * 72f / 25.4f;
            float titleWidth = photoTemplate && !sidebar ? width - photoWidth - 16 : width;
            float sideWidth = photoTemplate ? Math.max(width * .27f, 50 * 72f / 25.4f) : width * .27f, gap = 22;
            float tintWidth = sidebar ? margin + sideWidth + gap / 2 : 0;
            var heading = new Layout(doc, font, margin, titleWidth, margin, margin, margin, design, color, tintWidth);
            var columns = new ArrayList<Layout>();
            columns.add(heading);
            if (photoTemplate && !sidebar) heading.photo(margin + width - photoWidth, heading.y, photoWidth, photoHeight);
            String name = heading.sanitize(c.name().isBlank() ? (english ? "Resume" : "个人简历") : c.name());
            if (heading.stringWidth(name, 23) > titleWidth) heading.paragraph(name, 23, color);
            else heading.line(name, 23, color, layout.equals("campus"));
            if (!sidebar) heading.paragraph(String.join("  |  ", java.util.stream.Stream.of(c.phone(), c.email(), c.city()).filter(s -> !s.isBlank()).toList()), 9, Color.DARK_GRAY);
            if (photoTemplate && !sidebar) heading.y = Math.min(heading.y, PDRectangle.A4.getHeight() - margin - photoHeight);
            heading.width = width; heading.rule(); heading.y -= 14;
            if (sidebar) {
                float firstTop = PDRectangle.A4.getHeight() - heading.y;
                var side = new Layout(doc, font, margin, sideWidth, firstTop, margin, margin, design, color, tintWidth);
                if (photoTemplate) { side.photo(margin + (sideWidth - photoWidth) / 2, side.y, photoWidth, photoHeight); side.y -= photoHeight + 16; }
                side.groupHeader(english ? "CONTACT" : "联系方式");
                for (String value : new String[]{c.phone(), c.email(), c.city()}) if (!value.isBlank()) side.paragraph(value, 9, Color.DARK_GRAY);
                side.y -= 12;
                var main = new Layout(doc, font, margin + sideWidth + gap, width - sideWidth - gap, firstTop, margin, margin, design, color, tintWidth);
                columns.add(side);
                columns.add(main);
                var sideSections = new ArrayList<ResumeSnapshot.Section>();
                var mainSections = new ArrayList<ResumeSnapshot.Section>();
                for (var section : version.snapshot().sections()) {
                    (Set.of("SKILL", "LANGUAGE", "CERTIFICATE").contains(section.kind()) ? sideSections : mainSections).add(section);
                }
                side.sections(sideSections, english);
                main.sections(mainSections, english);
            } else heading.sections(version.snapshot().sections(), english);
            for (int i = 0; i < doc.getNumberOfPages(); i++) {
                try (var stream = new PDPageContentStream(doc, doc.getPage(i), PDPageContentStream.AppendMode.APPEND, true, true)) {
                    stream.beginText(); stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 8); stream.setNonStrokingColor(Color.GRAY);
                    stream.newLineAtOffset(PDRectangle.A4.getWidth() - margin - 30, 22); stream.showText((i + 1) + " / " + doc.getNumberOfPages()); stream.endText();
                }
            }
            int pages = doc.getNumberOfPages();
            int lastPageLines = columns.stream().filter(column -> column.page == pages - 1).mapToInt(column -> column.lines).sum();
            doc.getDocumentInformation().setTitle(english ? "Resume" : "个人简历");
            doc.save(output);
            return new RenderedPdf(output.toByteArray(), pages, lastPageLines);
        } catch (ResumeException e) { throw e; }
        catch (IllegalArgumentException e) { throw new ResumeException(422, "RESUME_PDF_GLYPH_UNSUPPORTED", "导出字体不支持正文中的部分字符，请调整字符或配置完整字体。"); }
        catch (IOException e) { throw new ResumeException(503, "RESUME_EXPORT_UNAVAILABLE", "PDF 导出暂不可用，已保存版本未改变。"); }
    }
    private PDFont font(PDDocument doc, Version v) throws IOException {
        String text = v.contact().toString() + v.snapshot().sections().toString();
        if (ResumeRules.layout(v.design().templateId()).equals("english") && text.codePoints().noneMatch(cp -> cp > 255)) return new PDType1Font(Standard14Fonts.FontName.TIMES_ROMAN);
        var paths = new ArrayList<String>();
        if (!configuredFont.isBlank()) paths.add(configuredFont);
        paths.addAll(java.util.List.of(
            "C:/Windows/Fonts/Deng.ttf",
            "C:/Windows/Fonts/msyh.ttc",
            "C:/Windows/Fonts/simhei.ttf",
            "/System/Library/Fonts/STHeiti Light.ttc",
            "/usr/share/fonts/truetype/noto/NotoSansSC-Regular.ttf",
            "/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc",
            "/usr/share/fonts/truetype/wqy/wqy-zenhei.ttf"
        ));
        for (String value : paths) {
            Path path = Path.of(value);
            if (!Files.isRegularFile(path)) continue;
            if (value.toLowerCase(Locale.ROOT).endsWith(".ttc")) {
                try (var collection = new TrueTypeCollection(path.toFile())) {
                    var selected = new ArrayList<org.apache.fontbox.ttf.TrueTypeFont>(1);
                    collection.processAllFonts(ttf -> { if (selected.isEmpty()) selected.add(ttf); });
                    if (!selected.isEmpty()) return PDType0Font.load(doc, selected.getFirst(), true);
                } catch (IOException ignored) { }
            } else {
                return PDType0Font.load(doc, path.toFile());
            }
        }
        if (text.codePoints().anyMatch(cp -> cp > 255) || !v.snapshot().language().equals("en"))
            throw new ResumeException(503, "RESUME_PDF_FONT_MISSING", "服务器尚未安装中文导出字体，请配置 RESUME_PDF_FONT 为可嵌入的中文 TTF 字体路径。");
        return new PDType1Font(Standard14Fonts.FontName.HELVETICA);
    }
    private static class Layout {
        final PDDocument doc; final PDFont font; final float x, pageTop, bottom; final Design design; final Color color; final float tintWidth;
        int page = 0, lines = 0; float y, width;
        Layout(PDDocument doc, PDFont font, float x, float width, float firstTop, float pageTop, float bottom, Design design, Color color, float tintWidth) throws IOException {
            this.doc = doc; this.font = font; this.x = x; this.width = width; this.pageTop = pageTop; this.bottom = bottom; this.design = design; this.color = color; this.tintWidth = tintWidth;
            y = PDRectangle.A4.getHeight() - firstTop; ensure();
        }
        void ensure() throws IOException {
            while (doc.getNumberOfPages() <= page) {
                var p = new PDPage(PDRectangle.A4); doc.addPage(p);
                try (var s = new PDPageContentStream(doc, p)) {
                    if (tintWidth > 0) { s.setNonStrokingColor(new Color(242, 246, 252)); s.addRect(0, 0, tintWidth, PDRectangle.A4.getHeight()); s.fill(); }
                    if (ResumeRules.layout(design.templateId()).equals("business")) { s.setNonStrokingColor(color); s.addRect(0, PDRectangle.A4.getHeight() - 12, PDRectangle.A4.getWidth(), 12); s.fill(); }
                    if (ResumeRules.layout(design.templateId()).equals("technical")) { s.setNonStrokingColor(color); s.addRect(0, 0, 7, PDRectangle.A4.getHeight()); s.fill(); }
                }
            }
        }
        void photo(float left, float topY, float photoWidth, float photoHeight) throws IOException {
            if (design.photo() == null) return;
            var image = JPEGFactory.createFromImage(doc, ResumePhotoRules.image(design.photo()), .95f, 300);
            try (var stream = new PDPageContentStream(doc, doc.getPage(page), PDPageContentStream.AppendMode.APPEND, true, true)) {
                stream.drawImage(image, left, topY - photoHeight, photoWidth, photoHeight);
            }
        }
        void room(float height) throws IOException {
            // The full line height already includes leading. Keep the chosen margin and a
            // 6 pt gap above the footer (baseline 22 pt, 8 pt text) without counting whitespace twice.
            if (y - height < Math.max(bottom, 36)) {
                page++; lines = 0;
                y = PDRectangle.A4.getHeight() - Math.max(pageTop, 42);
                ensure();
            }
        }
        String sanitize(String input) {
            if (input == null || input.isEmpty()) return "";
            String normalized = input
                .replace('\u2022', '·').replace('\u25CF', '·').replace('\u25AA', '·')
                .replace('\u2013', '-').replace('\u2014', '-').replace('\u2212', '-')
                .replace('\u2713', '√').replace('\u2714', '√').replace('\u00A0', ' ')
                .replace('\t', ' ').replace("\r", "");
            var sb = new StringBuilder(normalized.length());
            for (int cp : normalized.codePoints().toArray()) {
                if (cp == '\n') { sb.append('\n'); continue; }
                if (Character.isISOControl(cp)) continue;
                String ch = new String(Character.toChars(cp));
                try {
                    font.getStringWidth(ch);
                    sb.append(ch);
                } catch (IllegalArgumentException | IOException unsupported) {
                    // Gracefully skip unsupported glyphs (e.g., color emoji) instead of aborting export.
                }
            }
            return sb.toString();
        }
        float stringWidth(String value, float size) throws IOException {
            return font.getStringWidth(value) * size / 1000f;
        }
        void line(String value, float size, Color ink, boolean center) throws IOException {
            String safe = sanitize(value);
            if (safe.isBlank()) { y -= size * .5f; return; }
            room(size * (float)design.lineHeight());
            lines++;
            try (var s = new PDPageContentStream(doc, doc.getPage(page), PDPageContentStream.AppendMode.APPEND, true, true)) {
                s.beginText(); s.setFont(font, size); s.setNonStrokingColor(ink);
                float offset = center ? Math.max(0, (width - stringWidth(safe, size)) / 2) : 0;
                s.newLineAtOffset(x + offset, y - size); s.showText(safe); s.endText();
            }
            y -= size * (float)design.lineHeight();
        }
        void paragraph(String value, float size, Color ink) throws IOException {
            String safe = sanitize(value);
            for (String paragraph : safe.split("\n", -1)) {
                // Blank separators must not create trailing pages containing only a footer.
                if (paragraph.isBlank()) { y -= size * .5f; continue; }
                var tokens = tokenize(paragraph);
                var row = new StringBuilder();
                for (String token : tokens) {
                    if (row.isEmpty()) {
                        appendToken(row, token, size, ink);
                    } else if (stringWidth(row + token, size) <= width) {
                        row.append(token);
                    } else {
                        line(row.toString().stripTrailing(), size, ink, false);
                        row.setLength(0);
                        String trimmed = token.stripLeading();
                        if (!trimmed.isEmpty()) appendToken(row, trimmed, size, ink);
                    }
                }
                if (!row.isEmpty()) line(row.toString().stripTrailing(), size, ink, false);
            }
        }
        private void appendToken(StringBuilder row, String token, float size, Color ink) throws IOException {
            if (stringWidth(token, size) <= width) { row.append(token); return; }
            for (int cp : token.codePoints().toArray()) {
                String ch = new String(Character.toChars(cp));
                if (!row.isEmpty() && stringWidth(row + ch, size) > width) {
                    line(row.toString(), size, ink, false);
                    row.setLength(0);
                }
                row.append(ch);
            }
        }
        private static List<String> tokenize(String paragraph) {
            var tokens = new ArrayList<String>();
            var word = new StringBuilder();
            for (int cp : paragraph.codePoints().toArray()) {
                boolean asciiWord = (cp >= 'A' && cp <= 'Z') || (cp >= 'a' && cp <= 'z') || (cp >= '0' && cp <= '9')
                        || cp == '_' || cp == '-' || cp == '.' || cp == '/' || cp == '@' || cp == '+' || cp == '#';
                if (asciiWord) {
                    word.appendCodePoint(cp);
                } else {
                    if (!word.isEmpty()) { tokens.add(word.toString()); word.setLength(0); }
                    String glyph = new String(Character.toChars(cp));
                    // Keep closing punctuation with its word, including a short CJK ending in narrow columns.
                    if ("，。、；：！？）》」』】”’％".indexOf(cp) >= 0 && !tokens.isEmpty()
                            && !tokens.getLast().isBlank() && tokens.getLast().length() <= 64) {
                        String tail = tokens.removeLast();
                        if (singleHan(tail) && !tokens.isEmpty() && singleHan(tokens.getLast())) tail = tokens.removeLast() + tail;
                        glyph = tail + glyph;
                    }
                    tokens.add(glyph);
                }
            }
            if (!word.isEmpty()) tokens.add(word.toString());
            return tokens;
        }
        private static boolean singleHan(String token) {
            return token.codePointCount(0, token.length()) == 1 && Character.isIdeographic(token.codePointAt(0));
        }
        void rule() throws IOException {
            try (var s = new PDPageContentStream(doc, doc.getPage(page), PDPageContentStream.AppendMode.APPEND, true, true)) {
                s.setStrokingColor(color); s.setLineWidth(ResumeRules.layout(design.templateId()).equals("campus") ? 1.6f : .6f); s.moveTo(x, y - 4); s.lineTo(x + width, y - 4); s.stroke();
            }
            y -= 9;
        }
        void groupHeader(String label) throws IOException {
            room(52);
            paragraph(label, design.fontSize() + 2, color);
            rule();
            y -= 3;
        }
        void sections(List<ResumeSnapshot.Section> sections, boolean english) throws IOException {
            String previousKind = null;
            for (var section : sections) {
                float size = design.fontSize(), leading = (float) design.lineHeight();
                boolean metadata = !section.organization().isBlank() || !section.startDate().isBlank() || !section.endDate().isBlank();
                float firstLines = (size + .5f + (metadata ? Math.max(8.5f, size - 1) : 0) + size) * leading;
                if (!Objects.equals(previousKind, section.kind())) {
                    if (previousKind != null) y -= 4;
                    // Keep the group label with at least the first title, metadata and a line of body text.
                    room((size + 2) * leading + 12 + firstLines);
                    groupHeader(kind(section.kind(), english));
                    previousKind = section.kind();
                }
                room(firstLines);
                sectionItem(section);
            }
        }
        void sectionItem(ResumeSnapshot.Section s) throws IOException {
            paragraph(s.title(), design.fontSize() + 0.5f, new Color(20, 28, 38));
            String dates = s.startDate() + (s.endDate().isBlank() ? "" : " - " + s.endDate());
            String details = String.join("  |  ", java.util.stream.Stream.of(s.organization(), dates).filter(v -> !v.isBlank()).toList());
            if (!details.isBlank()) paragraph(details, Math.max(8.5f, design.fontSize() - 1f), Color.DARK_GRAY);
            paragraph(s.content(), design.fontSize(), new Color(40, 48, 56));
            y -= ResumeRules.layout(design.templateId()).equals("technical") ? 8 : 11;
        }
        static String kind(String kind, boolean english) {
            if (english) return switch (kind) { case "EDUCATION" -> "Education"; case "SKILL" -> "Skills"; case "PROJECT" -> "Projects"; case "INTERNSHIP" -> "Experience"; case "RESEARCH" -> "Research"; case "LANGUAGE" -> "Languages"; default -> "Activities & Achievements"; };
            return switch (kind) { case "EDUCATION" -> "教育背景"; case "SKILL" -> "专业技能"; case "PROJECT" -> "项目经历"; case "INTERNSHIP" -> "实习经历"; case "RESEARCH" -> "科研经历"; case "COMPETITION" -> "竞赛经历"; case "CAMPUS" -> "校园经历"; case "HONOR" -> "荣誉奖项"; case "CERTIFICATE" -> "证书"; case "LANGUAGE" -> "语言能力"; case "SELF_EVALUATION" -> "个人简介"; default -> "其他经历"; };
        }
    }
}
