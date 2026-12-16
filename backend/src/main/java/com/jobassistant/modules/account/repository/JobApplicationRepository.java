package com.jobassistant.modules.account.repository;

import com.jobassistant.modules.account.domain.JobApplication;
import com.jobassistant.modules.account.domain.JobApplication.Details;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Types;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
@Profile({"mysql", "account-test"})
public class JobApplicationRepository {
    private static final String SELECT = """
        SELECT id, company, position_name, stage, next_at_ms, note, row_version, created_at_ms, updated_at_ms
          FROM account_job_application WHERE owner_id = :owner AND deleted = FALSE
        """;
    private static final RowMapper<JobApplication> ROW = (rs, row) -> {
        Long nextAt = rs.getObject("next_at_ms", Long.class);
        return new JobApplication(
            rs.getString("id"), rs.getString("company"), rs.getString("position_name"), rs.getString("stage"),
            nextAt == null ? null : Instant.ofEpochMilli(nextAt), rs.getString("note"), rs.getLong("row_version"),
            Instant.ofEpochMilli(rs.getLong("created_at_ms")), Instant.ofEpochMilli(rs.getLong("updated_at_ms"))
        );
    };

    private final JdbcClient jdbc;

    public JobApplicationRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<JobApplication> list(String owner) {
        return jdbc.sql(SELECT + " ORDER BY updated_at_ms DESC, id")
            .param("owner", owner).query(ROW).list();
    }

    public Optional<JobApplication> find(String owner, String id) {
        return jdbc.sql(SELECT + " AND id = :id")
            .param("owner", owner).param("id", id).query(ROW).optional();
    }

    public record Receipt(String id, String requestHash) { }

    public Optional<Receipt> receipt(String owner, String requestId) {
        return jdbc.sql("""
            SELECT id, request_hash FROM account_job_application
             WHERE owner_id = :owner AND request_id = :request
            """).param("owner", owner).param("request", requestId)
            .query((rs, row) -> new Receipt(rs.getString("id"), rs.getString("request_hash"))).optional();
    }

    public void insert(String owner, String id, String requestId, String hash, Details details, long now) {
        var statement = jdbc.sql("""
            INSERT INTO account_job_application
                (id, owner_id, request_id, request_hash, company, position_name, stage,
                 next_at_ms, note, row_version, created_at_ms, updated_at_ms)
            VALUES (:id, :owner, :request, :hash, :company, :position, :stage, :next, :note, 1, :now, :now)
            """).param("owner", owner).param("id", id).param("request", requestId).param("hash", hash);
        bind(statement, details, now).update();
    }

    public int update(String owner, String id, long version, Details details, long now) {
        var statement = jdbc.sql("""
            UPDATE account_job_application
               SET company = :company, position_name = :position, stage = :stage,
                   next_at_ms = :next, note = :note, updated_at_ms = :now, row_version = row_version + 1
             WHERE owner_id = :owner AND id = :id AND row_version = :version AND deleted = FALSE
            """).param("owner", owner).param("id", id).param("version", version);
        return bind(statement, details, now).update();
    }

    private JdbcClient.StatementSpec bind(JdbcClient.StatementSpec query, Details details, long now) {
        return query.param("company", details.company()).param("position", details.position())
            .param("stage", details.stage()).param("note", details.note()).param("now", now)
            .param("next", details.nextAt() == null ? null : details.nextAt().toEpochMilli(), Types.BIGINT);
    }

    public int delete(String owner, String id, long version, long now) {
        // Retain the opaque request key so a delayed retry cannot resurrect an erased record.
        return jdbc.sql("""
            UPDATE account_job_application
               SET deleted = TRUE, company = NULL, position_name = NULL, stage = NULL, note = NULL,
                   next_at_ms = NULL, request_hash = NULL, updated_at_ms = :now, row_version = row_version + 1
             WHERE owner_id = :owner AND id = :id AND row_version = :version AND deleted = FALSE
            """).param("owner", owner).param("id", id).param("version", version).param("now", now).update();
    }
}
