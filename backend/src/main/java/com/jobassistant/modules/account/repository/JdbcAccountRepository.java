package com.jobassistant.modules.account.repository;

import com.jobassistant.modules.account.domain.AccountUser;
import com.jobassistant.modules.account.api.AdminUserSummary;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
@Profile({"mysql", "account-test"})
public class JdbcAccountRepository implements AccountRepository {
    private static final String COLUMNS = "id, username, username_normalized, password_hash, role, status, "
        + "auth_version, row_version, created_at, updated_at";
    private static final RowMapper<AccountUser> MAPPER = (rs, rowNumber) -> new AccountUser(
        rs.getString("id"), rs.getString("username"), rs.getString("username_normalized"),
        rs.getString("password_hash"), rs.getString("role"), rs.getString("status"),
        rs.getLong("auth_version"), rs.getLong("row_version"),
        rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("updated_at").toInstant()
    );
    private final JdbcClient jdbc;
    private static final String USER_FILTER = """
        WHERE (:query = '' OR username_normalized LIKE :pattern ESCAPE '!')
          AND (:status = '' OR status = :status)
        """;

    public JdbcAccountRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<AccountUser> findById(String userId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM account_user WHERE id = :id")
            .param("id", userId).query(MAPPER).optional();
    }

    @Override
    public Optional<AccountUser> findByUsernameNormalized(String usernameNormalized) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM account_user WHERE username_normalized = :username")
            .param("username", usernameNormalized).query(MAPPER).optional();
    }

    @Override
    @Transactional
    public void insert(AccountUser user) {
        jdbc.sql("""
            INSERT INTO account_user
                (id, username, username_normalized, password_hash, role, status,
                 auth_version, row_version, created_at, updated_at)
            VALUES (:id, :username, :usernameNormalized, :passwordHash, :role, :status,
                    :authVersion, :rowVersion, :createdAt, :updatedAt)
            """)
            .param("id", user.userId()).param("username", user.username())
            .param("usernameNormalized", user.usernameNormalized()).param("passwordHash", user.passwordHash())
            .param("role", user.role()).param("status", user.status())
            .param("authVersion", user.authVersion()).param("rowVersion", user.rowVersion())
            .param("createdAt", Timestamp.from(user.createdAt())).param("updatedAt", Timestamp.from(user.updatedAt()))
            .update();
    }

    @Override
    public List<AdminUserSummary> listUsers(String query, String status, long offset, int size) {
        return jdbc.sql("SELECT id, COALESCE(username, '') AS username, role, status, created_at, row_version FROM account_user "
            + USER_FILTER + " ORDER BY created_at DESC, id ASC LIMIT :size OFFSET :offset")
            .param("query", query).param("pattern", searchPattern(query)).param("status", status)
            .param("size", size).param("offset", offset)
            .query((rs, rowNumber) -> new AdminUserSummary(rs.getString("id"), rs.getString("username"),
                rs.getString("role"), rs.getString("status"), rs.getTimestamp("created_at").toInstant(), rs.getLong("row_version")))
            .list();
    }

    @Override
    public long countUsers(String query, String status) {
        return jdbc.sql("SELECT COUNT(*) FROM account_user " + USER_FILTER)
            .param("query", query).param("pattern", searchPattern(query)).param("status", status)
            .query(Long.class).single();
    }

    private static String searchPattern(String query) {
        return "%" + query.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }

    @Override
    public Optional<AccountUser> findByIdForUpdate(String userId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM account_user WHERE id = :id FOR UPDATE")
            .param("id", userId).query(MAPPER).optional();
    }

    @Override
    public int updateStatus(String userId, String status, long expectedVersion, Instant now) {
        return jdbc.sql("""
            UPDATE account_user
               SET status = :status, auth_version = auth_version + 1, row_version = row_version + 1, updated_at = :now
             WHERE id = :id AND row_version = :expectedVersion
               AND role = 'STUDENT' AND status IN ('ACTIVE', 'DISABLED') AND status <> :status
            """).param("status", status).param("now", Timestamp.from(now))
            .param("id", userId).param("expectedVersion", expectedVersion).update();
    }

    @Override
    public void appendAudit(String actorId, String action, String targetId, Instant occurredAt, String requestId) {
        jdbc.sql("""
            INSERT INTO account_audit_event (id, actor_id, action, target_id, result, occurred_at, request_id)
            VALUES (:id, :actorId, :action, :targetId, 'SUCCESS', :occurredAt, :requestId)
            """).param("id", UUID.randomUUID().toString()).param("actorId", actorId)
            .param("action", action).param("targetId", targetId)
            .param("occurredAt", Timestamp.from(occurredAt)).param("requestId", requestId).update();
    }

    @Override public Optional<byte[]> findAvatar(String userId) {
        return jdbc.sql("SELECT avatar_png FROM account_user WHERE id=:id AND status='ACTIVE'")
            .param("id", userId).query((rs, row) -> rs.getBytes("avatar_png")).optional();
    }
    @Override public int updateAvatar(String userId, byte[] png, Instant now) {
        return jdbc.sql("UPDATE account_user SET avatar_png=:png, row_version=row_version+1, updated_at=:now WHERE id=:id AND status='ACTIVE'")
            .param("png", png, java.sql.Types.BLOB).param("now", Timestamp.from(now)).param("id", userId).update();
    }

    @Override
    public int updatePassword(String userId, String passwordHash, long expectedVersion, Instant now) {
        return jdbc.sql("""
            UPDATE account_user
               SET password_hash = :hash, auth_version = auth_version + 1,
                   row_version = row_version + 1, updated_at = :now
             WHERE id = :id AND row_version = :version AND status = 'ACTIVE'
            """).param("hash", passwordHash).param("now", Timestamp.from(now))
            .param("id", userId).param("version", expectedVersion).update();
    }

    @Override
    public void lockAdministratorBootstrap() {
        jdbc.sql("SELECT id FROM account_admin_bootstrap_lock WHERE id = 1 FOR UPDATE").query(Integer.class).single();
    }

    @Override
    public long countAdministrators() {
        return jdbc.sql("SELECT COUNT(*) FROM account_user WHERE role = 'ADMIN'").query(Long.class).single();
    }

    @Override
    public int promoteBootstrapAdministrator(String userId) {
        return jdbc.sql("""
            UPDATE account_user SET role = 'ADMIN', auth_version = auth_version + 1, row_version = row_version + 1
             WHERE id = :id AND role = 'STUDENT' AND status = 'ACTIVE' AND row_version = 1
            """).param("id", userId).update();
    }
}
