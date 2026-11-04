package com.jobassistant.modules.resume.service;

import com.jobassistant.modules.resume.api.ResumeModels.*;
import com.jobassistant.modules.resume.api.ResumeSnapshot;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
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
    public byte[] render(Version version) {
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
            var heading = new Layout(doc, font, margin, titleWidth, margin, margin, design, color, sidebar);
            if (photoTemplate && !sidebar) heading.photo(margin + width - photoWidth, heading.y, photoWidth, photoHeight);
            String name = c.name().isBlank() ? (english ? "Resume" : "个人简历") : c.name();
            if (font.getStringWidth(name) * 23 / 1000 > titleWidth) heading.paragraph(name, 23, color);
            else heading.line(name, 23, color, layout.equals("campus"));
            if (!sidebar) heading.paragraph(String.join("  |  ", java.util.stream.Stream.of(c.phone(), c.email(), c.city()).filter(s -> !s.isBlank()).toList()), 9, Color.DARK_GRAY);
            if (photoTemplate && !sidebar) heading.y = Math.min(heading.y, PDRectangle.A4.getHeight() - margin - photoHeight);
            heading.width = width; heading.rule(); heading.y -= 14;
            if (sidebar) {
                float sideWidth = photoTemplate ? Math.max(width * .27f, 50 * 72f / 25.4f) : width * .27f, gap = 22;
                var side = new Layout(doc, font, margin, sideWidth, PDRectangle.A4.getHeight() - heading.y, margin, design, color, true);
                if (photoTemplate) { side.photo(margin + (sideWidth - photoWidth) / 2, side.y, photoWidth, photoHeight); side.y -= photoHeight + 16; }
                side.paragraph(english ? "CONTACT" : "联系方式", 12, color);
                for (String value : new String[]{c.phone(), c.email(), c.city()}) if (!value.isBlank()) side.paragraph(value, 9, Color.DARK_GRAY);
                side.y -= 14;
                var main = new Layout(doc, font, margin + sideWidth + gap, width - sideWidth - gap, PDRectangle.A4.getHeight() - heading.y, margin, design, color, true);
                for (var section : version.snapshot().sections()) {
                    (Set.of("SKILL", "LANGUAGE", "CERTIFICATE").contains(section.kind()) ? side : main).section(section, english);
                }
            } else for (var section : version.snapshot().sections()) heading.section(section, english);
            for (int i = 0; i < doc.getNumberOfPages(); i++) {
                try (var stream = new PDPageContentStream(doc, doc.getPage(i), PDPageContentStream.AppendMode.APPEND, true, true)) {
                    stream.beginText(); stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 8); stream.setNonStrokingColor(Color.GRAY);
                    stream.newLineAtOffset(PDRectangle.A4.getWidth() - margin - 30, 22); stream.showText((i + 1) + " / " + doc.getNumberOfPages()); stream.endText();
                }
            }
            doc.getDocumentInformation().setTitle(english ? "Resume" : "个人简历"); doc.save(output); return output.toByteArray();
        } catch (ResumeException e) { throw e; }
        catch (IllegalArgumentException e) { throw new ResumeException(422, "RESUME_PDF_GLYPH_UNSUPPORTED", "导出字体不支持正文中的部分字符，请调整字符或配置完整字体。"); }
        catch (IOException e) { throw new ResumeException(503, "RESUME_EXPORT_UNAVAILABLE", "PDF 导出暂不可用，已保存版本未改变。"); }
    }
    private PDFont font(PDDocument doc, Version v) throws IOException {
        String text = v.contact().toString() + v.snapshot().sections().toString();
        if (ResumeRules.layout(v.design().templateId()).equals("english") && text.codePoints().noneMatch(cp -> cp > 255)) return new PDType1Font(Standard14Fonts.FontName.TIMES_ROMAN);
        var paths = new ArrayList<String>(); if (!configuredFont.isBlank()) paths.add(configuredFont);
        paths.addAll(java.util.List.of("C:/Windows/Fonts/simhei.ttf", "/usr/share/fonts/truetype/noto/NotoSansSC-Regular.ttf", "/usr/share/fonts/truetype/wqy/wqy-zenhei.ttf"));
        for (String value : paths) if (Files.isRegularFile(Path.of(value))) return PDType0Font.load(doc, new File(value));
        if (text.codePoints().anyMatch(cp -> cp > 255) || !v.snapshot().language().equals("en"))
            throw new ResumeException(503, "RESUME_PDF_FONT_MISSING", "服务器尚未安装中文导出字体，请配置 RESUME_PDF_FONT 为可嵌入的中文 TTF 字体路径。");
        return new PDType1Font(Standard14Fonts.FontName.HELVETICA);
    }
    private static class Layout {
        final PDDocument doc; final PDFont font; final float x, top, bottom; final Design design; final Color color; final boolean sidebar;
        int page = 0; float y, width;
        Layout(PDDocument doc, PDFont font, float x, float width, float top, float bottom, Design design, Color color, boolean sidebar) throws IOException {
            this.doc = doc; this.font = font; this.x = x; this.width = width; this.top = top; this.bottom = bottom; this.design = design; this.color = color; this.sidebar = sidebar;
            y = PDRectangle.A4.getHeight() - top; ensure();
        }
        void ensure() throws IOException {
            while (doc.getNumberOfPages() <= page) {
                var p = new PDPage(PDRectangle.A4); doc.addPage(p);
                try (var s = new PDPageContentStream(doc, p)) {
                    if (sidebar) { s.setNonStrokingColor(new Color(240, 245, 243)); s.addRect(0, 0, PDRectangle.A4.getWidth() * .31f, PDRectangle.A4.getHeight()); s.fill(); }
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
            if (y - height < bottom + 10) { page++; y = PDRectangle.A4.getHeight() - Math.max(top, 42); ensure(); }
        }
        void line(String value, float size, Color ink, boolean center) throws IOException {
            room(size * (float)design.lineHeight());
            try (var s = new PDPageContentStream(doc, doc.getPage(page), PDPageContentStream.AppendMode.APPEND, true, true)) {
                s.beginText(); s.setFont(font, size); s.setNonStrokingColor(ink);
                float offset = center ? Math.max(0, (width - font.getStringWidth(value) * size / 1000) / 2) : 0;
                s.newLineAtOffset(x + offset, y - size); s.showText(value); s.endText();
            }
            y -= size * (float)design.lineHeight();
        }
        void paragraph(String value, float size, Color ink) throws IOException {
            for (String paragraph : value.replace('\t', ' ').replace("\r", "").split("\n", -1)) {
                StringBuilder row = new StringBuilder();
                for (int cp : paragraph.codePoints().toArray()) {
                    String next = new String(Character.toChars(cp));
                    if (!row.isEmpty() && font.getStringWidth(row + next) * size / 1000 > width) { line(row.toString(), size, ink, false); row.setLength(0); }
                    row.append(next);
                }
                if (!row.isEmpty()) line(row.toString(), size, ink, false); else { room(size); y -= size * .5f; }
            }
        }
        void rule() throws IOException {
            try (var s = new PDPageContentStream(doc, doc.getPage(page), PDPageContentStream.AppendMode.APPEND, true, true)) {
                s.setStrokingColor(color); s.setLineWidth(ResumeRules.layout(design.templateId()).equals("campus") ? 2 : .6f); s.moveTo(x, y - 6); s.lineTo(x + width, y - 6); s.stroke();
            }
            y -= 10;
        }
        void section(ResumeSnapshot.Section s, boolean english) throws IOException {
            room(70); paragraph(kind(s.kind(), english) + " / " + s.title(), design.fontSize() + 1, color);
            String dates = s.startDate() + (s.endDate().isBlank() ? "" : " - " + s.endDate());
            String details = String.join("  |  ", java.util.stream.Stream.of(s.organization(), dates).filter(v -> !v.isBlank()).toList());
            if (!details.isBlank()) paragraph(details, 9, Color.DARK_GRAY);
            paragraph(s.content(), design.fontSize(), new Color(40, 48, 45));
            y -= ResumeRules.layout(design.templateId()).equals("technical") ? 10 : 16;
            if (Set.of("campus", "business").contains(ResumeRules.layout(design.templateId()))) rule();
        }
        static String kind(String kind, boolean english) {
            if (english) return switch (kind) { case "EDUCATION" -> "Education"; case "SKILL" -> "Skills"; case "PROJECT" -> "Projects"; case "INTERNSHIP" -> "Experience"; case "RESEARCH" -> "Research"; case "LANGUAGE" -> "Languages"; default -> "Activities & achievements"; };
            return switch (kind) { case "EDUCATION" -> "教育背景"; case "SKILL" -> "专业技能"; case "PROJECT" -> "项目经历"; case "INTERNSHIP" -> "实习经历"; case "RESEARCH" -> "科研经历"; case "COMPETITION" -> "竞赛经历"; case "CAMPUS" -> "校园经历"; case "HONOR" -> "荣誉奖项"; case "CERTIFICATE" -> "证书"; case "LANGUAGE" -> "语言能力"; case "SELF_EVALUATION" -> "个人简介"; default -> "其他经历"; };
        }
    }
}
