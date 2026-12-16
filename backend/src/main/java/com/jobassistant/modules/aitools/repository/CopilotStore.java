package com.jobassistant.modules.aitools.repository;

import java.time.Instant;
import java.util.*;
import com.jobassistant.modules.aitools.service.CopilotException;

/** Owner-scoped E aggregates. Candidate and audit are committed together with the conversation. */
public interface CopilotStore {
    enum Kind { CONVERSATION, SCORE }
    record Entry(Kind kind, String id, String owner, String parentId, String taskId, String requestId,
                 long revision, String payload, Instant createdAt, Instant expiresAt) { }
    Optional<Entry> find(Kind kind, String owner, String id);
    List<Entry> list(Kind kind, String owner, String parentId);
    Optional<Entry> task(String owner, String taskId);
    Entry save(Entry entry);
    void deleteConversation(String owner, String id, long revision);
    default void deleteOwner(String owner) { }
    void purgeExpired(String owner, Instant now);
    boolean persistent();
    static CopilotException conflict() { return new CopilotException(409, "CONCURRENT_UPDATE", "记录已变化，请刷新后重试。"); }
    static CopilotException unavailable() { return new CopilotException(503, "AI_TOOLS_STORAGE_UNAVAILABLE", "AI 工具存储暂不可用，未确认保存成功，请稍后重试。"); }
}
