package com.jobassistant.modules.account.api.orchestration;

/** Implement in the owning module. Never claim no data without inspecting its own storage and tasks. */
public interface AccountDeletionParticipant {
    String module();
    boolean ready();
    DeletionParticipantResult prepare(DeletionTaskContext context);
    DeletionParticipantResult cleanup(DeletionTaskContext context);
}
