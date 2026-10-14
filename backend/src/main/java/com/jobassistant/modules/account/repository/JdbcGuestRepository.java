package com.jobassistant.modules.account.repository;

import com.jobassistant.modules.account.domain.AccountGuest;
import java.sql.Timestamp;
import java.util.Optional;
import java.time.Instant;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Profile({"mysql", "account-test"})
public class JdbcGuestRepository implements GuestRepository {
    private static final String COLUMNS = "id, token_hash, status, expires_at, bound_user_id, row_version, created_at";
    private static final RowMapper<AccountGuest> MAPPER = (rs, rowNumber) -> new AccountGuest(
        rs.getString("id"), rs.getString("token_hash"), rs.getString("status"),
        rs.getTimestamp("expires_at").toInstant(), rs.getString("bound_user_id"),
        rs.getLong("row_version"), rs.getTimestamp("created_at").toInstant()
    );
    private final JdbcClient jdbc;

    public JdbcGuestRepository(JdbcClient jdbc) { this.jdbc = jdbc; }

    @Override
    public Optional<AccountGuest> findByTokenHash(String tokenHash) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM account_guest WHERE token_hash = :tokenHash")
            .param("tokenHash", tokenHash).query(MAPPER).optional();
    }

    @Override
    public Optional<AccountGuest> findById(String guestId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM account_guest WHERE id = :id")
            .param("id", guestId).query(MAPPER).optional();
    }

    @Override
    @Transactional
    public void insert(AccountGuest guest) {
        jdbc.sql("""
            INSERT INTO account_guest
                (id, token_hash, status, expires_at, bound_user_id, row_version, created_at)
            VALUES (:id, :tokenHash, :status, :expiresAt, :boundUserId, :rowVersion, :createdAt)
            """)
            .param("id", guest.guestId()).param("tokenHash", guest.tokenHash()).param("status", guest.status())
            .param("expiresAt", Timestamp.from(guest.expiresAt())).param("boundUserId", guest.boundUserId())
            .param("rowVersion", guest.rowVersion()).param("createdAt", Timestamp.from(guest.createdAt()))
            .update();
    }

    @Override
    @Transactional
    public boolean revokeActive(String guestId, long expectedVersion) {
        return jdbc.sql("""
            UPDATE account_guest SET status = 'REVOKED', row_version = row_version + 1
            WHERE id = :id AND status = 'ACTIVE' AND bound_user_id IS NULL AND row_version = :expectedVersion
            """)
            .param("id", guestId).param("expectedVersion", expectedVersion).update() == 1;
    }

    @Override public Optional<AccountGuest> findByIdForUpdate(String guestId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM account_guest WHERE id=:id FOR UPDATE")
            .param("id", guestId).query(MAPPER).optional();
    }
    @Override public boolean bindActive(String guestId, String userId, long expectedVersion, Instant now) {
        return jdbc.sql("""
            UPDATE account_guest SET status='BOUND',bound_user_id=:user,row_version=row_version+1
            WHERE id=:id AND status='ACTIVE' AND bound_user_id IS NULL AND row_version=:version AND expires_at>:now
            """).param("id", guestId).param("user", userId).param("version", expectedVersion).param("now", Timestamp.from(now)).update() == 1;
    }
}
