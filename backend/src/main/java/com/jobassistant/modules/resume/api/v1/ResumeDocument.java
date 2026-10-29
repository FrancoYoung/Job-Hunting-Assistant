package com.jobassistant.modules.resume.api.v1;

import java.util.List;
import static com.jobassistant.modules.resume.api.v1.ContractChecks.*;

/** D-owned P1 draft. Kept separate from the existing ResumeSnapshot consumed by E. */
public record ResumeDocument(String schemaVersion, String language, Header header,
        List<Section> sections, Layout layout, Photo photo) {
    public ResumeDocument {
        if (!"resume.v1".equals(schemaVersion) || !"zh-CN".equals(language)) {
            throw new IllegalArgumentException("Only resume.v1 with zh-CN is supported");
        }
        required(header, "header"); required(layout, "layout");
        sections = list(sections, "sections", 1, 12);
        unique(sections, Section::sectionId, "sections");
        unique(sections.stream().flatMap(s -> s.entries().stream()).toList(), Entry::entryId, "entries");
    }

    public record Header(String name, String headline, List<Contact> contacts) {
        public Header {
            name = text(name, "name", 80); headline = text(headline, "headline", 160);
            contacts = list(contacts, "contacts", 0, 6);
        }
    }
    public record Contact(String label, String value, String url) {
        public Contact {
            label = text(label, "contact label", 40); value = text(value, "contact value", 320);
            url = ContractChecks.url(url);
        }
    }
    public record Section(String sectionId, String title, List<Entry> entries) {
        public Section {
            sectionId = id(sectionId, "sectionId"); title = text(title, "section title", 80);
            entries = list(entries, "entries", 1, 30);
        }
    }
    public record Entry(String entryId, String title, String subtitle, String period, List<Bullet> bullets) {
        public Entry {
            entryId = id(entryId, "entryId"); title = text(title, "entry title", 160);
            subtitle = optionalText(subtitle, "subtitle", 160); period = optionalText(period, "period", 80);
            bullets = list(bullets, "bullets", 1, 20);
        }
    }
    public enum Verification { CONFIRMED, MANUAL_UNVERIFIED }
    public record Bullet(String text, List<String> factIds, Verification verification) {
        public Bullet {
            text = ContractChecks.text(text, "bullet text", 1200);
            factIds = list(factIds, "factIds", 0, 32);
            factIds.forEach(v -> id(v, "factId")); unique(factIds, v -> v, "factIds");
            required(verification, "verification");
            if (verification == Verification.CONFIRMED && factIds.isEmpty()) {
                throw new IllegalArgumentException("CONFIRMED requires confirmed fact references");
            }
        }
    }
    public record Layout(String templateId, double fontSizePt, double marginMm, double lineHeight, double sectionGapPt) {
        public Layout {
            if (!"classic-cn-a4-v1".equals(templateId)) throw new IllegalArgumentException("Unsupported templateId");
            range(fontSizePt, 10.5, 11.5, "fontSizePt"); range(marginMm, 16, 20, "marginMm");
            range(lineHeight, 1.12, 1.22, "lineHeight"); range(sectionGapPt, 6, 10, "sectionGapPt");
        }
        public static Layout defaults() { return new Layout("classic-cn-a4-v1", 10.5, 16, 1.15, 6); }
    }
    public record Photo(String assetId, String sha256, String mediaType, int widthPx, int heightPx) {
        public Photo {
            assetId = id(assetId, "assetId"); sha256 = hash(sha256, "photo sha256");
            if (!"image/png".equals(mediaType)) throw new IllegalArgumentException("Only normalized PNG photos are supported");
            range(widthPx, 32, 2048, "widthPx"); range(heightPx, 32, 2048, "heightPx");
        }
    }
}
