package com.jobassistant.modules.jobs.service;

import com.jobassistant.modules.jobs.api.JobsDataLifecycleApi;
import com.jobassistant.modules.jobs.domain.JobModels.Kind;
import org.springframework.stereotype.Service;
import java.util.List;

@Service
public class JobsDataLifecycleService implements JobsDataLifecycleApi {
    private final JobRecords records; private final JobsAccess access;
    public JobsDataLifecycleService(JobRecords records, JobsAccess access) { this.records = records; this.access = access; }
    public void deleteUserData(String userId) {
        access.admin(); CatalogService.required(userId, "用户编号", 100);
        // Idempotent when called again. A should disable the account before invoking cleanup.
        for (Kind kind : List.of(Kind.MATCH, Kind.SNAPSHOT, Kind.JD)) {
            for (var entry : records.store().list(kind)) if (entry.owner().equals(userId))
                records.store().delete(kind, entry.id(), entry.revision());
        }
    }
}
