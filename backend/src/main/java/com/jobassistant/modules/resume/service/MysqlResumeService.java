package com.jobassistant.modules.resume.service;

import com.jobassistant.modules.account.api.AccountApi;
import com.jobassistant.modules.account.api.orchestration.AccountWriteGuard;
import com.jobassistant.modules.resume.api.ResumeApi;
import com.jobassistant.modules.resume.api.ResumeSnapshot;
import com.jobassistant.modules.resume.api.v1.*;
import com.jobassistant.modules.resume.api.v1.WorkspaceModels.*;
import com.jobassistant.modules.resume.domain.ResumeRows.*;
import com.jobassistant.modules.resume.repository.ResumeRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** P2 persistence. All external generation, validation and rendering remain outside these short transactions. */
@Service
@Profile("mysql")
public class MysqlResumeService implements ResumeWorkspaceApi, ResumeTaskPublisher, ResumeApi {
    private final ResumeRepository repository;
    private final AccountApi accounts;
    private final AccountWriteGuard guard;
    private final TransactionTemplate transaction;
    private final TransactionTemplate reads;
    private final Clock clock;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private PdfExportService exportJobs;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ResumeGenerationService generationJobs;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jobassistant.modules.resume.repository.ResumeAiRepository aiRepository;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private org.springframework.beans.factory.ObjectProvider<com.jobassistant.modules.resume.service.ai.ResumeAiCollaborationService> aiJobs;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.jobassistant.modules.resume.repository.ResumePhotoRepository photos;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private org.springframework.beans.factory.ObjectProvider<ResumePhotoService> photoJobs;

    private void afterCommit(Runnable action) {
        org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
            new org.springframework.transaction.support.TransactionSynchronization() {
                @Override public void afterCommit() { action.run(); }
            });
    }

    public MysqlResumeService(ResumeRepository repository, AccountApi accounts, AccountWriteGuard guard,
            PlatformTransactionManager manager, Clock clock) {
        this.repository = repository; this.accounts = accounts; this.guard = guard; this.clock = clock;
        this.transaction = new TransactionTemplate(manager);
        this.reads = new TransactionTemplate(manager); this.reads.setReadOnly(true);
    }

    private static String id(String value) {
        if (value == null || !value.matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}"))
            throw new IllegalArgumentException("Invalid resource identifier");
        return value;
    }
    private static String newId() { return UUID.randomUUID().toString(); }
    private Instant now() { return clock.instant().truncatedTo(ChronoUnit.MICROS); }
    private String user() { return id(accounts.currentUser().userId()); }
    private <T> T write(String owner, Supplier<T> action) {
        return transaction.execute(status -> { guard.requireActiveUserForWrite(owner); return action.get(); });
    }
    private DocumentRow owned(String resumeId, boolean lock) {
        var row = (lock ? repository.lockDocument(id(resumeId)) : repository.findDocument(id(resumeId)))
            .orElseThrow(ResumeException::missing);
        accounts.requireOwner("USER", row.owner());
        if (!"ACTIVE".equals(row.state())) throw ResumeException.missing();
        return row;
    }
    private DocumentRow activeWorkerDocument(TaskRow task) {
        var row = repository.lockDocument(task.resumeId()).orElseThrow(ResumeException::missing);
        if (!row.owner().equals(task.owner()) || !"ACTIVE".equals(row.state())) throw ResumeException.missing();
        return row;
    }
    private void baseline(DocumentRow row, String version, String revision) {
        if (!Objects.equals(row.currentVersion(), version) || !Objects.equals(row.currentRevision(), revision))
            throw ResumeException.conflict();
    }
    private static ResumeSummary summary(DocumentRow r) {
        return new ResumeSummary(r.id(), r.title(), r.currentVersion(), r.currentRevision(), r.createdAt(), r.updatedAt());
    }
    private static TaskView view(TaskRow t) {
        return new TaskView(t.id(), t.resumeId(), TaskKind.valueOf(t.kind()), t.baseVersion(), t.baseRevision(),
            t.state(), t.createdAt(), t.updatedAt());
    }
    private RevisionRow revisionRow(String resume, String version, String revision) {
        var v = repository.findVersion(id(version)).orElseThrow(ResumeException::missing);
        if (!v.resumeId().equals(resume)) throw ResumeException.missing();
        var r = repository.findRevision(revision == null ? v.headRevision() : id(revision)).orElseThrow(ResumeException::missing);
        if (!r.versionId().equals(v.id())) throw ResumeException.missing();
        return r;
    }
    private SavedResumeRevision content(DocumentRow doc, RevisionRow r) {
        return new SavedResumeRevision(doc.owner(), doc.id(), r.versionId(), r.id(),
            ContractJson.read(r.documentJson(), ResumeDocument.class),
            r.basisJson() == null ? null : ContractJson.read(r.basisJson(), InputBasis.class));
    }
    private SavedResumeRevision current(DocumentRow doc) {
        return doc.currentVersion() == null ? null : content(doc, revisionRow(doc.id(), doc.currentVersion(), doc.currentRevision()));
    }
    @Override public List<ResumeSummary> list() {
        String owner = user();
        return reads.execute(s -> repository.listDocuments(owner).stream().map(MysqlResumeService::summary).toList());
    }
    @Override public ResumeView get(String resumeId) {
        user(); return reads.execute(s -> { var row = owned(resumeId, false); return new ResumeView(summary(row), current(row)); });
    }
    @Override public List<VersionSummary> versions(String resumeId) {
        user(); return reads.execute(s -> { var doc = owned(resumeId, false);
            return repository.listVersions(doc.id()).stream().map(v -> new VersionSummary(v.id(), v.origin(),
                v.sourceVersion(), v.headRevision(), v.createdAt())).toList(); });
    }
    @Override public SavedResumeRevision revision(String resumeId, String versionId, String revision) {
        user(); return reads.execute(s -> { var doc = owned(resumeId, false);
            return content(doc, revisionRow(doc.id(), versionId, revision)); });
    }

    /** Account lock serializes even first-use idempotency keys; receipt and effect commit together. */
    private MutationReceipt mutate(String owner, String kind, String operation, String target, Object request,
            Supplier<MutationReceipt> action) {
        String digest = ContractDigests.sha256(Map.of("target", target, "request", request));
        return write(owner, () -> {
            var old = repository.findOperation(owner, operation);
            if (old.isPresent()) {
                var value = old.get();
                if (!kind.equals(value.kind()) || !digest.equals(value.requestHash()))
                    throw new ResumeException(409, "IDEMPOTENCY_CONFLICT", "操作标识已用于不同请求，请使用新的标识");
                var receipt = ContractJson.read(value.receiptJson(), MutationReceipt.class);
                // Deletion is final: retries must never resurrect a deleted result or claim it is still accessible.
                if (!"DELETE".equals(kind)) owned(receipt.resumeId(), true);
                return receipt;
            }
            MutationReceipt result = action.get();
            repository.insertOperation(new OperationRow(owner, operation, kind, digest, ContractJson.write(result), result.appliedAt()));
            return result;
        });
    }
    private MutationReceipt receipt(String operation, String kind, DocumentRow doc, String task, Instant time) {
        return new MutationReceipt(operation, kind, doc.id(), doc.currentVersion(), doc.currentRevision(), task, time);
    }
    private DocumentRow newDocument(String owner, String title, Instant time) {
        var doc = new DocumentRow(newId(), owner, title, "ACTIVE", null, null, time, time);
        repository.insertDocument(doc); return doc;
    }
    private DocumentRow setCurrent(DocumentRow doc, String version, String revision, Instant time) {
        var updated = new DocumentRow(doc.id(), doc.owner(), doc.title(), "ACTIVE", version, revision, doc.createdAt(), time);
        repository.updateDocument(updated); return updated;
    }
    private DocumentRow saveContent(DocumentRow doc, ResumeDocument document, InputBasis basis, String origin,
            String sourceVersion, boolean newVersion, Instant time) {
        String version = newVersion ? newId() : doc.currentVersion(), revision = newId();
        // Revalidate references even for an internal producer; constructor is not a substitute for provenance.
        new SavedResumeRevision(doc.owner(), doc.id(), version, revision, document, basis);
        if (newVersion) repository.insertVersion(new VersionRow(version, doc.id(), origin, sourceVersion, revision, time));
        repository.insertRevision(new RevisionRow(revision, version, ContractJson.write(document),
            basis == null ? null : ContractJson.write(basis), ContractDigests.sha256(document), time));
        repository.updateVersionHead(version, revision);
        return setCurrent(doc, version, revision, time);
    }
    @Override public MutationReceipt create(CreateRequest r) {
        String owner = user(); return mutate(owner, "CREATE", r.operationId(), "", r, () -> {
            Instant time = now(); return receipt(r.operationId(), "CREATE", newDocument(owner, r.title(), time), null, time); });
    }
    @Override public MutationReceipt rename(String resumeId, RenameRequest r) {
        String owner = user(); return mutate(owner, "RENAME", r.operationId(), id(resumeId), r, () -> {
            var doc = owned(resumeId, true); Instant time = now();
            var updated = new DocumentRow(doc.id(), doc.owner(), r.title(), doc.state(), doc.currentVersion(),
                doc.currentRevision(), doc.createdAt(), time);
            repository.updateDocument(updated); return receipt(r.operationId(), "RENAME", updated, null, time); });
    }
    private ResumeDocument manual(ResumeDocument input, SavedResumeRevision previous) {
        if (ContractJson.write(input).getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 512 * 1024)
            throw new IllegalArgumentException("Resume content too large");
        var old = previous == null ? null : previous.document();
        if (input.photo() != null && (old == null || !input.photo().equals(old.photo())))
            throw new ResumeException(503, "PHOTO_DEPENDENCY_NOT_READY", "照片所有权协议尚未接入，暂不能保存新的照片引用");
        Map<String, ResumeDocument.Entry> known = new HashMap<>();
        if (old != null) old.sections().forEach(s -> s.entries().forEach(e -> known.put(s.sectionId() + "/" + s.title() + "/" + e.entryId(), e)));
        var sections = input.sections().stream().map(s -> new ResumeDocument.Section(s.sectionId(), s.title(),
            s.entries().stream().map(e -> new ResumeDocument.Entry(e.entryId(), e.title(), e.subtitle(), e.period(),
                e.bullets().stream().map(b -> {
                    var prior = known.get(s.sectionId() + "/" + s.title() + "/" + e.entryId());
                    boolean unchanged = prior != null && prior.title().equals(e.title())
                        && Objects.equals(prior.subtitle(), e.subtitle()) && Objects.equals(prior.period(), e.period())
                        && prior.bullets().contains(b);
                    return unchanged ? b : new ResumeDocument.Bullet(b.text(), List.of(), ResumeDocument.Verification.MANUAL_UNVERIFIED);
                }).toList())).toList())).toList();
        return new ResumeDocument(input.schemaVersion(), input.language(), input.header(), sections, input.layout(), input.photo());
    }
    @Override public MutationReceipt save(String resumeId, SaveRequest r) {
        String owner = user(); return mutate(owner, "SAVE", r.operationId(), id(resumeId), r, () -> {
            var doc = owned(resumeId, true); baseline(doc, r.expectedVersionId(), r.expectedRevision());
            var old = current(doc); var document = manual(r.document(), old); Instant time = now();
            if (old != null && old.document().equals(document)) return receipt(r.operationId(), "SAVE", doc, null, time);
            var updated = saveContent(doc, document, old == null ? null : old.basis(), "MANUAL", null, old == null, time);
            return receipt(r.operationId(), "SAVE", updated, null, time); });
    }
    @Override public MutationReceipt copy(String resumeId, CopyRequest r) {
        String owner = user(); return mutate(owner, "COPY", r.operationId(), id(resumeId), r, () -> {
            var original = owned(resumeId, true); Instant time = now();
            SavedResumeRevision source = r.sourceVersionId() == null ? null
                : content(original, revisionRow(original.id(), r.sourceVersionId(), r.sourceRevision()));
            if (source == null && original.currentVersion() != null) throw ResumeException.conflict();
            var copy = newDocument(owner, r.title(), time);
            if(source!=null && source.document().photo()!=null){
                if(photos==null)throw new ResumeException(503,"PHOTO_MISSING","历史照片资源不可用");
                photos.freeze(owner,copy.id(),source.document().photo(),photos.read(owner,original.id(),source.document().photo()));
            }
            if (source != null) copy = saveContent(copy, source.document(), source.basis(), "COPY", source.versionId(), true, time);
            return receipt(r.operationId(), "COPY", copy, null, time); });
    }
    /** Replay before contacting E: an uncertain response never requires the mutable source asset again. */
    public MutationReceipt photoReceipt(String resumeId,PhotoModels.Apply request){
        String owner=user();return write(owner,()->{
            owned(resumeId,true);var prior=repository.findOperation(owner,request.operationId());if(prior.isEmpty())return null;
            String hash=ContractDigests.sha256(Map.of("target",resumeId,"request",request));var operation=prior.get();
            if(!"APPLY_PHOTO".equals(operation.kind())||!hash.equals(operation.requestHash()))throw new ResumeException(409,"IDEMPOTENCY_CONFLICT","操作标识已用于不同请求");
            return ContractJson.read(operation.receiptJson(),MutationReceipt.class);
        });
    }
    /** Only the D photo service supplies this verified asset; browser save cannot introduce a photo reference. */
    public MutationReceipt applyPhoto(String resumeId,PhotoModels.Apply request,ResumePhotoProvider.Asset asset){
        String owner=user();return mutate(owner,"APPLY_PHOTO",request.operationId(),id(resumeId),request,()->{
            var doc=owned(resumeId,true);baseline(doc,request.expectedVersionId(),request.expectedRevision());var old=current(doc);
            if(old==null)throw new ResumeException(409,"CONTENT_NOT_READY","请先保存正文再应用照片");
            if(asset==null||!owner.equals(asset.ownerUserId())||!request.assetId().equals(asset.photo().assetId()))throw ResumeException.missing();
            if(!request.expectedSha256().equals(asset.photo().sha256()))throw new ResumeException(409,"PHOTO_CHANGED","照片已更新，请重新选择后应用");
            if(photos==null)throw new ResumeException(503,"PHOTO_DEPENDENCY_NOT_READY","照片快照存储不可用");
            photos.freeze(owner,doc.id(),asset.photo(),asset.bytes());
            var d=old.document();var updatedDocument=new ResumeDocument(d.schemaVersion(),d.language(),d.header(),d.sections(),d.layout(),asset.photo());
            Instant time=now();if(d.equals(updatedDocument))return receipt(request.operationId(),"APPLY_PHOTO",doc,null,time);
            var updated=saveContent(doc,updatedDocument,old.basis(),"MANUAL",null,false,time);
            return receipt(request.operationId(),"APPLY_PHOTO",updated,null,time);
        });
    }
    @Override public MutationReceipt restore(String resumeId, RestoreRequest r) {
        String owner = user(); return mutate(owner, "RESTORE", r.operationId(), id(resumeId), r, () -> {
            var doc = owned(resumeId, true); baseline(doc, r.expectedVersionId(), r.expectedRevision());
            var source = content(doc, revisionRow(doc.id(), r.sourceVersionId(), r.sourceRevision())); Instant time = now();
            var updated = saveContent(doc, source.document(), source.basis(), "RESTORE", source.versionId(), true, time);
            return receipt(r.operationId(), "RESTORE", updated, null, time); });
    }
    @Override public MutationReceipt delete(String resumeId, DeleteRequest r) {
        String owner = user(); return mutate(owner, "DELETE", r.operationId(), id(resumeId), r, () -> {
            var doc = owned(resumeId, true); baseline(doc, r.expectedVersionId(), r.expectedRevision()); Instant time = now();
            repository.deleteResumeContent(doc.id(), time);
            if (exportJobs != null) afterCommit(() -> exportJobs.cancelResume(doc.id()));
            if (generationJobs != null) afterCommit(() -> generationJobs.cancelResume(doc.id()));
            if (aiJobs != null) afterCommit(() -> { var ai = aiJobs.getIfAvailable(); if (ai != null) ai.cancelResume(doc.id()); });
            if (photoJobs != null) afterCommit(() -> { var photo = photoJobs.getIfAvailable(); if (photo != null) photo.cancelResume(doc.id()); });
            return new MutationReceipt(r.operationId(), "DELETE", doc.id(), null, null, null, time); });
    }
    @Override public MutationReceipt startTask(String resumeId, StartTaskRequest r) {
        String owner = user(); return mutate(owner, "START_TASK", r.operationId(), id(resumeId), r, () -> {
            var doc = owned(resumeId, true); baseline(doc, r.expectedVersionId(), r.expectedRevision());
            if (doc.currentVersion() == null && r.kind() != TaskKind.GENERATION)
                throw new ResumeException(409, "CONTENT_NOT_READY", "请先保存完整正文");
            Instant time = now(); String task = newId();
            repository.insertTask(new TaskRow(task, owner, doc.id(), r.kind().name(), doc.currentVersion(),
                doc.currentRevision(), "PENDING", null, time, time));
            return receipt(r.operationId(), "START_TASK", doc, task, time); });
    }
    private TaskRow ownedTask(DocumentRow doc, String taskId, boolean lock) {
        var task = (lock ? repository.lockTask(id(taskId)) : repository.findTask(id(taskId))).orElseThrow(ResumeException::missing);
        if (!task.resumeId().equals(doc.id()) || !task.owner().equals(doc.owner())) throw ResumeException.missing();
        return task;
    }
    @Override public TaskView task(String resumeId, String taskId) {
        user(); return reads.execute(s -> view(ownedTask(owned(resumeId, false), taskId, false)));
    }
    private TaskRow taskState(TaskRow t, String state, String payload) {
        var updated = new TaskRow(t.id(), t.owner(), t.resumeId(), t.kind(), t.baseVersion(), t.baseRevision(),
            state, payload, t.createdAt(), now()); repository.updateTask(updated); return updated;
    }
    @Override public TaskView requireActiveTask(String taskId) {
        var initial = repository.findTask(id(taskId)).orElseThrow(ResumeException::missing);
        return write(initial.owner(), () -> {
            var doc = activeWorkerDocument(initial); var task = repository.lockTask(taskId).orElseThrow(ResumeException::missing);
            if (!Set.of("PENDING", "READY").contains(task.state())) throw ResumeException.state();
            baseline(doc, task.baseVersion(), task.baseRevision()); return view(task); });
    }
    @Override public void publishCandidate(CandidateEnvelope candidate) {
        Objects.requireNonNull(candidate, "candidate");
        var initial = repository.findTask(candidate.taskId()).orElseThrow(ResumeException::missing);
        write(initial.owner(), () -> {
            var doc = activeWorkerDocument(initial); var task = repository.lockTask(initial.id()).orElseThrow(ResumeException::missing);
            if (!task.owner().equals(candidate.ownerUserId()) || !task.resumeId().equals(candidate.resumeId())
                    || !Objects.equals(task.baseVersion(), candidate.baseVersionId()) || !Objects.equals(task.baseRevision(), candidate.baseRevision()))
                throw ResumeException.missing();
            if (!"CANDIDATE".equals(task.kind())) throw ResumeException.state();
            baseline(doc, task.baseVersion(), task.baseRevision());
            if (!candidate.expiresAt().isAfter(now()) || candidate.validation().checkedAt().isAfter(now()))
                throw new ResumeException(409, "CANDIDATE_EXPIRED", "候选校验已过期或时间无效");
            if (candidate.status() != CandidateEnvelope.Status.READY && candidate.status() != CandidateEnvelope.Status.BLOCKED)
                throw ResumeException.state();
            String payload = ContractJson.write(candidate);
            if (payload.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 512 * 1024)
                throw new IllegalArgumentException("Candidate too large");
            if (Objects.equals(task.payloadJson(), payload) && task.state().equals(candidate.status().name())) return null;
            if (!"PENDING".equals(task.state())) throw ResumeException.state();
            var saved = current(doc);
            if (candidate.candidateDocument().photo() != null && !candidate.candidateDocument().photo().equals(saved.document().photo()))
                throw new ResumeException(503, "PHOTO_DEPENDENCY_NOT_READY", "照片所有权协议尚未接入");
            taskState(task, candidate.status().name(), payload); return null; });
    }
    @Override public MutationReceipt confirm(String resumeId, CandidateEnvelope.ConfirmRequest r) {
        String owner = user(), operation = "confirm:" + ContractDigests.sha256(r.taskId());
        return mutate(owner, "CONFIRM", operation, id(resumeId), r, () -> {
            var doc = owned(resumeId, true); var task = ownedTask(doc, r.taskId(), true);
            if (!"READY".equals(task.state()) || !"CANDIDATE".equals(task.kind())) throw ResumeException.state();
            var c = ContractJson.read(task.payloadJson(), CandidateEnvelope.class);
            if (!c.expiresAt().isAfter(now())) throw new ResumeException(409, "CANDIDATE_EXPIRED", "候选已过期，请重新生成");
            baseline(doc, c.baseVersionId(), c.baseRevision());
            if (!doc.owner().equals(c.ownerUserId()) || !doc.id().equals(c.resumeId()) || !task.id().equals(c.taskId())
                    || c.status() != CandidateEnvelope.Status.READY) throw ResumeException.state();
            Instant time = now(); var updated = saveContent(doc, c.candidateDocument(), c.basis(), "AI_CONFIRMED", null, true, time);
            // Retain the trusted validation binding for audit; private payload is erased on deletion.
            taskState(task, "CONFIRMED", task.payloadJson());
            if (aiRepository != null) aiRepository.enqueue(owner, new CandidateEnvelope.SaveReceipt(task.id(), doc.id(), updated.currentVersion(), updated.currentRevision(), c.contentSha256(), time));
            return receipt(operation, "CONFIRM", updated, task.id(), time); });
    }
    @Override public TaskView abandon(String resumeId, CandidateEnvelope.ConfirmRequest r) {
        String owner = user(); return write(owner, () -> {
            var doc = owned(resumeId, true); var task = ownedTask(doc, r.taskId(), true);
            if (!"CANDIDATE".equals(task.kind())) throw ResumeException.state();
            if ("ABANDONED".equals(task.state())) return view(task);
            if (!Set.of("PENDING", "READY", "BLOCKED").contains(task.state())) throw ResumeException.state();
            repository.deleteCandidateExports(task.id());
            if (exportJobs != null) afterCommit(() -> exportJobs.cancelCandidate(task.id()));
            return view(taskState(task, "ABANDONED", null)); });
    }
    @Override public ResumeSnapshot getSnapshot(String resumeId, String versionId) {
        var saved = revision(resumeId, versionId, null);
        if (saved.basis() == null) throw new ResumeException(409, "INPUT_BASIS_REQUIRED", "尚无确认事实与岗位依据，不能用于 AI 操作");
        var sections = saved.document().sections().stream().map(s -> new ResumeSnapshot.Section(s.sectionId(), s.title(),
            s.entries().stream().map(e -> e.title() + (e.subtitle() == null ? "" : "\n" + e.subtitle())
                + (e.period() == null ? "" : "\n" + e.period()) + "\n"
                + String.join("\n", e.bullets().stream().map(ResumeDocument.Bullet::text).toList()))
                .collect(java.util.stream.Collectors.joining("\n\n")),
            s.entries().stream().flatMap(e -> e.bullets().stream()).flatMap(b -> b.factIds().stream()).distinct().toList())).toList();
        return new ResumeSnapshot(saved.resumeId(), saved.versionId(), saved.revision(), saved.document().language(),
            saved.basis().target().targetId(), saved.basis().target().revision(), saved.basis().profile().revision(), sections);
    }
}
