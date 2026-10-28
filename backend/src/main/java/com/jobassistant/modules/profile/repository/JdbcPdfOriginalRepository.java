package com.jobassistant.modules.profile.repository;

import com.jobassistant.modules.profile.api.PdfOriginal;
import com.jobassistant.modules.profile.api.ProfileOwner;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;

@Repository
@Profile("mysql")
public class JdbcPdfOriginalRepository implements PdfOriginalRepository {
    private final JdbcTemplate jdbc;
    public JdbcPdfOriginalRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public void store(ProfileOwner owner, PdfOriginal original, byte[] content) {
        jdbc.update("INSERT INTO profile_pdf_original (owner_kind, owner_id, import_id, file_name, file_size, page_count, created_at, content) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
            owner.kind(), owner.id(), original.importId(), original.fileName(), original.size(), original.pageCount(), Timestamp.from(original.createdAt()), content);
    }
    public List<PdfOriginal> list(ProfileOwner owner) {
        return jdbc.query("SELECT import_id, file_name, file_size, page_count, created_at FROM profile_pdf_original WHERE owner_kind = ? AND owner_id = ? ORDER BY created_at DESC",
            (rs, row) -> new PdfOriginal(rs.getString(1), rs.getString(2), rs.getLong(3), rs.getInt(4), rs.getTimestamp(5).toInstant()), owner.kind(), owner.id());
    }
    public Optional<byte[]> read(ProfileOwner owner, String importId) {
        return jdbc.query("SELECT content FROM profile_pdf_original WHERE owner_kind = ? AND owner_id = ? AND import_id = ?",
            (rs, row) -> rs.getBytes(1), owner.kind(), owner.id(), importId).stream().findFirst();
    }
    public boolean delete(ProfileOwner owner, String importId) {
        return jdbc.update("DELETE FROM profile_pdf_original WHERE owner_kind = ? AND owner_id = ? AND import_id = ?", owner.kind(), owner.id(), importId) == 1;
    }
    public void deleteAll(ProfileOwner owner) { jdbc.update("DELETE FROM profile_pdf_original WHERE owner_kind = ? AND owner_id = ?", owner.kind(), owner.id()); }
    public void moveGuestOriginals(String guestId, String userId) {
        jdbc.update("UPDATE profile_pdf_original SET owner_kind = 'USER', owner_id = ? WHERE owner_kind = 'GUEST' AND owner_id = ?", userId, guestId);
    }
}
