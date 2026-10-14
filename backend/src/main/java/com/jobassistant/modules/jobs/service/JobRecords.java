package com.jobassistant.modules.jobs.service;

import com.jobassistant.modules.jobs.repository.JobsStore;
import com.jobassistant.modules.jobs.domain.JobModels.*;
import tools.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import java.util.*;

@Component
public class JobRecords {
    private final JobsStore store;
    private final ObjectMapper mapper;
    public JobRecords(JobsStore store, ObjectMapper mapper) { this.store = store; this.mapper = mapper; }
    public Entry entry(Kind kind, String id) { return store.find(kind, id).orElseThrow(JobsException::missing); }
    public <T> T decode(Entry entry, Class<T> type) { return mapper.readValue(entry.payload(), type); }
    public <T> Resource<T> resource(Entry entry, Class<T> type) {
        return new Resource<>(entry.id(), entry.revision(), entry.updatedAt(), decode(entry, type));
    }
    public <T> Resource<T> get(Kind kind, String id, Class<T> type) { return resource(entry(kind, id), type); }
    public <T> List<Resource<T>> list(Kind kind, Class<T> type) {
        return store.list(kind).stream().map(e -> resource(e, type)).toList();
    }
    public <T> Resource<T> save(Kind kind, String id, String owner, long revision, T value, Class<T> type) {
        return resource(store.save(kind, id, owner, revision, mapper.writeValueAsString(value)), type);
    }
    public JobsStore store() { return store; }
    public static String id() { return UUID.randomUUID().toString(); }
}
