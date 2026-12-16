package com.jobassistant.modules.jobs.service;

import com.jobassistant.modules.account.api.orchestration.*;
import java.util.LinkedHashSet;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Owner C deletion participant: removes user and bound-guest private JDs, snapshots, and matches. */
@Component
@Profile("mysql")
public class JobsAccountDeletionParticipant implements AccountDeletionParticipant {
    private final JobRecords records;
    private final AccountDeletionAuthority authority;

    public JobsAccountDeletionParticipant(JobRecords records, AccountDeletionAuthority authority) {
        this.records = records;
        this.authority = authority;
    }

    @Override public String module() { return "jobs"; }
    @Override public boolean ready() { return "MYSQL".equals(records.store().mode()); }

    @Override @Transactional
    public DeletionParticipantResult prepare(DeletionTaskContext context) {
        authority.lockForWrite(context, module(), DeletionPhase.PREPARE);
        authority.sourceGuestIds(context, module());
        return DeletionParticipantResult.completed();
    }

    @Override @Transactional
    public DeletionParticipantResult cleanup(DeletionTaskContext context) {
        authority.lockForWrite(context, module(), DeletionPhase.CLEANUP);
        var owners = new LinkedHashSet<String>();
        owners.add(context.targetUserId());
        owners.add("USER:" + context.targetUserId());
        for (String guestId : authority.sourceGuestIds(context, module())) {
            owners.add(guestId);
            owners.add("GUEST:" + guestId);
        }
        for (String owner : owners) {
            records.store().deleteOwner(owner);
        }
        return DeletionParticipantResult.completed();
    }
}
