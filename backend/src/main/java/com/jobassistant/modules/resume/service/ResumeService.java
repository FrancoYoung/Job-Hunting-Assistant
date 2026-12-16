package com.jobassistant.modules.resume.service;

import com.jobassistant.modules.resume.api.*;
import com.jobassistant.modules.resume.api.ResumeModels.*;
import com.jobassistant.modules.resume.repository.ResumeStore;
import com.jobassistant.modules.profile.api.*;
import com.jobassistant.modules.jobs.api.JobsApi;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/** D alone publishes formal resumes. E writes only through the explicit public answer-context API. */
@Service
public class ResumeService implements ResumeApi {
    private static final Duration CONFIRMATION_LEASE = Duration.ofMinutes(5);
    record ConfirmationStart(View view, boolean alreadyConfirmed) { }
    public record Receipt(String key, String fingerprint, String versionId) {
        private static final java.util.regex.Pattern SELECTION_LENGTH = java.util.regex.Pattern.compile("[1-9][0-9]{0,2}:");

        static String sectionFingerprint(Collection<String> selected) {
            return selected.stream().sorted().map(id -> id.length() + ":" + id).collect(java.util.stream.Collectors.joining());
        }

        /** Decode the original selection even if the published version has since been edited. */
        List<String> selectedSectionIds() {
            if (fingerprint == null || fingerprint.isEmpty()) return null;
            var ids = new ArrayList<String>();
            var lengthPrefix = SELECTION_LENGTH.matcher(fingerprint);
            int offset = 0;
            while (offset < fingerprint.length()) {
                if (ids.size() == 20 || !lengthPrefix.region(offset, fingerprint.length()).lookingAt()) return null;
                int start = lengthPrefix.end();
                int length = Integer.parseInt(fingerprint, offset, start - 1, 10);
                if (length > 100 || length > fingerprint.length() - start) return null;
                String id = fingerprint.substring(start, start + length);
                try { ResumeRules.text(id, 100, true); }
                catch (ResumeException invalidId) { return null; }
                if (!ids.isEmpty() && ids.getLast().compareTo(id) >= 0) return null;
                ids.add(id);
                offset = start + length;
            }
            return List.copyOf(ids);
        }
    }
    public record Document(String name, String currentVersionId, List<Version> versions, List<Receipt> receipts) { }
    private final ResumeStore store;
    private final ResumeAccess access;
    private final ProfileApi profiles;
    private final JobsApi jobs;
    private final ObjectMapper mapper;
    private final ResumeGenerationService generation;
    public ResumeService(ResumeStore store, ResumeAccess access, ProfileApi profiles, JobsApi jobs, ObjectMapper mapper, ResumeGenerationService generation) {
        this.store = store; this.access = access; this.profiles = profiles; this.jobs = jobs; this.mapper = mapper;
        this.generation = generation;
    }
    public String mode() { return store.mode(); }
    public String owner() { return access.owner(); }
    public ResumeGenerationService.Materials facts() { return generation.materials(profiles.getConfirmedDetails(owner())); }
    @Override public ResumeSnapshot refreshAnswerFacts(ResumeSnapshot expected, String profileRevision, String requestId) {
        if (expected == null) throw ResumeException.invalid("简历依据不能为空。");
        ResumeRules.text(requestId, 100, true);
        String owner = owner();
        return access.write(owner, () -> {
            var entry = owned(expected.resumeId()); var document = decode(entry); var version = current(document);
            String key = "answers:" + requestId, fingerprint = expected.versionId() + ":" + expected.revision() + ":" + profileRevision;
            var receipt = document.receipts().stream().filter(r -> r.key().equals(key)).findFirst();
            if (receipt.isPresent()) {
                if (!receipt.get().fingerprint().equals(fingerprint) || !receipt.get().versionId().equals(document.currentVersionId())) throw ResumeException.conflict();
                return version.snapshot();
            }
            if (!version.snapshot().equals(expected)) throw ResumeException.conflict();
            var facts = profiles.getConfirmedSnapshot(owner);
            if (!facts.revision().equals(profileRevision) || !facts.profileId().equals(profiles.getConfirmedDetails(owner).profileId())) throw ResumeException.conflict();
            var ids = facts.facts().stream().filter(ProfileSnapshot.Fact::confirmed).map(ProfileSnapshot.Fact::factId).collect(java.util.stream.Collectors.toSet());
            if (expected.sections().stream().anyMatch(s -> !ids.containsAll(s.factIds()))) throw ResumeException.conflict();
            requireCurrentTarget(expected);
            var rebound = new ResumeSnapshot(expected.resumeId(), expected.versionId(), expected.revision(), expected.language(), expected.targetId(), expected.targetRevision(), profileRevision, expected.sections());
            var saved = append(entry, document, rebound, version.contact(), version.design(), "问答补充经历依据", key, fingerprint, null);
            return saved.versions().stream().filter(v -> v.id().equals(saved.currentVersionId())).findFirst().orElseThrow().snapshot();
        });
    }
    public List<Summary> list() {
        return store.list(owner()).stream().map(e -> { var d = decode(e); return new Summary(e.id(), d.name(), d.currentVersionId(), e.revision(), e.updatedAt(), mode()); }).toList();
    }
    public View get(String id) { return view(owned(id)); }
    public ResumeStore.Entry owned(String id) { return store.find(id, owner()).orElseThrow(ResumeException::missing); }
    public Document decode(ResumeStore.Entry entry) { return mapper.readValue(entry.payload(), Document.class); }
    public Version current(Document d) { return d.versions().stream().filter(v -> v.id().equals(d.currentVersionId())).findFirst().orElseThrow(ResumeException::missing); }
    public Version version(String id, String versionId) { return decode(owned(id)).versions().stream().filter(v -> v.id().equals(versionId)).findFirst().orElseThrow(ResumeException::missing); }
    @Override public ResumeSnapshot getSnapshot(String resumeId, String versionId) { return version(resumeId, versionId).snapshot(); }
    @Override public ResumeSnapshot getCurrentSnapshot(String resumeId) { return current(decode(owned(resumeId))).snapshot(); }
    @Override public Contact getContact(String resumeId, String versionId) { return version(resumeId, versionId).contact(); }
    @Override public ProposalAdoption getProposalAdoption(String resumeId, String taskId) {
        ResumeRules.text(taskId, 100, true);
        var d = decode(owned(resumeId));
        var receipt = d.receipts().stream().filter(r -> r.key().equals("proposal:" + taskId)).findFirst();
        if (receipt.isEmpty()) return new ProposalAdoption("NOT_ADOPTED", resumeId, null, 0, null, null, false);
        int index = proposalVersionIndex(d, receipt.get(), taskId);
        var version = d.versions().get(index);
        return new ProposalAdoption("ADOPTED", resumeId, version.id(), index + 1, version.label(), version.createdAt(),
            version.id().equals(d.currentVersionId()), receipt.get().selectedSectionIds());
    }
    private int proposalVersionIndex(Document d, Receipt receipt, String taskId) {
        for (int i = 0; i < d.versions().size(); i++) {
            var version = d.versions().get(i);
            if (version.id().equals(receipt.versionId()) && taskId.equals(version.taskId())) return i;
        }
        throw ResumeException.missing();
    }
    public View create(Create input) {
        if (input == null) throw ResumeException.invalid("请填写简历信息。");
        ResumeRules.text(input.name(), 100, true); ResumeRules.text(input.requestId(), 100, true);
        if (!Set.of("zh-CN", "en").contains(input.language() == null ? "" : input.language()) || input.factIds() == null || input.factIds().isEmpty()
                || input.factIds().size() > 20 || new HashSet<>(input.factIds()).size() != input.factIds().size()) throw ResumeException.invalid("请选择 1–20 条已确认经历和简历语言。");
        if (input.contact() != null) ResumeRules.contact(input.contact());
        var design = ResumeRules.design(input.design()); String owner = owner();
        String id = UUID.nameUUIDFromBytes((owner + "|create|" + input.requestId()).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
        String fingerprint = mapper.writeValueAsString(input);
        return access.write(owner, () -> {
            var existing = store.find(id, owner);
            if (existing.isPresent()) {
                if (!decode(existing.get()).receipts().getFirst().fingerprint().equals(fingerprint)) throw ResumeException.conflict();
                return view(existing.get());
            }
            if (store.list(owner).size() >= 100) throw ResumeException.invalid("最多保存 100 份简历，请先整理旧简历。");
            var facts = profiles.getConfirmedDetails(owner);
            String targetId = input.targetId() == null ? "" : input.targetId();
            var target = targetId.isBlank() ? null : jobs.getTarget(targetId);
            if ((input.expectedProfileRevision() != null && !input.expectedProfileRevision().equals(facts.revision()))
                    || (input.expectedTargetRevision() != null && !input.expectedTargetRevision().equals(target == null ? "" : target.revision())))
                throw new ResumeException(409, "RESUME_SOURCE_CHANGED", "经历库或岗位已更新，请重新读取并核对选材。");
            var sections = generation.assemble(facts, input.factIds());
            String versionId = UUID.randomUUID().toString();
            var snapshot = new ResumeSnapshot(id, versionId, UUID.randomUUID().toString(), input.language(), targetId, target == null ? "" : target.revision(), facts.revision(), sections);
            ResumeRules.snapshot(snapshot);
            var basic = facts.basics();
            var contact = input.contact() != null ? input.contact() : new Contact(basic.name(), basic.phone(), basic.email(), basic.city());
            var version = new Version(versionId, "初始版本", Instant.now(), snapshot, contact, design, null);
            return view(store.save(id, owner, 0, mapper.writeValueAsString(new Document(input.name().trim(), versionId, List.of(version), List.of(new Receipt("create", fingerprint, versionId))))));
        });
    }
    public View save(String id, Save input) {
        if (input == null) throw ResumeException.invalid("保存内容不能为空。");
        ResumeRules.text(input.name(), 100, true); ResumeRules.snapshot(input.snapshot()); ResumeRules.contact(input.contact()); var design = ResumeRules.design(input.design());
        String owner = owner();
        return access.write(owner, () -> {
            var entry = owned(id); var d = decode(entry); var old = current(d);
            if (entry.revision() != input.baseRevision() || !id.equals(input.snapshot().resumeId()) || !old.id().equals(input.snapshot().versionId()) || !old.snapshot().revision().equals(input.snapshot().revision())) throw ResumeException.conflict();
            var currentFacts = profiles.getConfirmedSnapshot(owner);
            if (!currentFacts.revision().equals(input.snapshot().profileRevision())) throw ResumeException.conflict();
            Set<String> validIds = new HashSet<>(); currentFacts.facts().stream().filter(ProfileSnapshot.Fact::confirmed).forEach(f -> validIds.add(f.factId()));
            if (input.snapshot().sections().stream().anyMatch(s -> !validIds.containsAll(s.factIds()))) throw ResumeException.invalid("存在无效的事实引用。");
            var target = input.snapshot().targetId().isBlank() ? null : jobs.getTarget(input.snapshot().targetId());
            var s = input.snapshot();
            var updated = new ResumeSnapshot(id, old.id(), UUID.randomUUID().toString(), s.language(), s.targetId(), target == null ? "" : target.revision(), currentFacts.revision(), List.copyOf(s.sections()));
            var replacement = new Version(old.id(), old.label(), old.createdAt(), updated, input.contact(), design, old.taskId());
            return persist(entry, new Document(input.name().trim(), d.currentVersionId(), d.versions().stream().map(v -> v.id().equals(old.id()) ? replacement : v).toList(), d.receipts()));
        });
    }
    ConfirmationStart reserveConfirmation(String id, String taskId, String fingerprint, String token) {
        String owner = owner();
        return access.write(owner, () -> {
            var entry = owned(id);
            var document = decode(entry);
            var receipt = document.receipts().stream().filter(r -> r.key().equals("proposal:" + taskId)).findFirst();
            if (receipt.isPresent()) {
                proposalVersionIndex(document, receipt.get(), taskId);
                if (fingerprint != null && !fingerprint.equals(receipt.get().fingerprint())) throw ResumeException.conflict();
                return new ConfirmationStart(view(entry), true);
            }
            var now = Instant.now();
            if (!store.reserveConfirmation(id, taskId, token, now, now.plus(CONFIRMATION_LEASE))) throw ResumeException.confirming();
            return new ConfirmationStart(view(entry), false);
        });
    }
    void releaseConfirmation(String id, String taskId, String token) {
        String owner = owner();
        access.write(owner, () -> { store.releaseConfirmation(id, taskId, token); return null; });
    }
    void requireCurrentTarget(ResumeSnapshot snapshot) {
        if (!snapshot.targetId().isBlank() && !snapshot.targetRevision().equals(jobs.getTarget(snapshot.targetId()).revision()))
            throw ResumeException.conflict();
    }
    View publishCandidate(String id, long revision, String taskId, String fingerprint, ResumeSnapshot candidate, String token) {
        String owner = owner();
        return access.write(owner, () -> {
            var entry = owned(id); var d = decode(entry); var version = current(d); var old = version.snapshot();
            if (entry.revision() != revision || !old.versionId().equals(candidate.versionId()) || !old.revision().equals(candidate.revision()) || !id.equals(candidate.resumeId()) || !old.targetId().equals(candidate.targetId()) || !old.targetRevision().equals(candidate.targetRevision())) throw ResumeException.conflict();
            if (!profiles.getConfirmedSnapshot(owner).revision().equals(candidate.profileRevision())) throw ResumeException.conflict();
            requireCurrentTarget(candidate);
            var document = appendVersion(entry, d, candidate, version.contact(), version.design(), "AI 优化", "proposal:" + taskId, fingerprint, taskId);
            return view(store.saveConfirmed(id, owner, revision, mapper.writeValueAsString(document), taskId, token, Instant.now()));
        });
    }
    public View restore(String id, Restore input) {
        if (input == null) throw ResumeException.invalid("请选择版本。");
        ResumeRules.text(input.requestId(), 100, true); String owner = owner();
        return access.write(owner, () -> {
            var e = owned(id); var d = decode(e); String fingerprint = input.versionId();
            var receipt = d.receipts().stream().filter(r -> r.key().equals("restore:" + input.requestId())).findFirst();
            if (receipt.isPresent()) { if (!receipt.get().fingerprint().equals(fingerprint)) throw ResumeException.conflict(); return view(e); }
            if (e.revision() != input.baseRevision()) throw ResumeException.conflict();
            var old = d.versions().stream().filter(v -> v.id().equals(input.versionId())).findFirst().orElseThrow(ResumeException::missing);
            return append(e, d, old.snapshot(), old.contact(), old.design(), "恢复历史版本", "restore:" + input.requestId(), fingerprint, null);
        });
    }
    public View copy(String id, Copy input) {
        if (input == null) throw ResumeException.invalid("复制请求无效。");
        ResumeRules.text(input.requestId(), 100, true); String owner = owner();
        String newId = UUID.nameUUIDFromBytes((owner + "|copy|" + id + "|" + input.requestId()).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
        return access.write(owner, () -> {
            var source = owned(id); var existing = store.find(newId, owner); if (existing.isPresent()) return view(existing.get());
            if (source.revision() != input.baseRevision()) throw ResumeException.conflict();
            if (store.list(owner).size() >= 100) throw ResumeException.invalid("最多保存 100 份简历。");
            var d = decode(source); var old = current(d); var s = old.snapshot(); String versionId = UUID.randomUUID().toString();
            var snapshot = new ResumeSnapshot(newId, versionId, UUID.randomUUID().toString(), s.language(), s.targetId(), s.targetRevision(), s.profileRevision(), s.sections());
            var version = new Version(versionId, "复制版本", Instant.now(), snapshot, old.contact(), old.design(), null);
            String name = d.name().length() > 95 ? d.name().substring(0, 95) : d.name();
            return view(store.save(newId, owner, 0, mapper.writeValueAsString(new Document(name + " 副本", versionId, List.of(version), List.of()))));
        });
    }
    public void delete(String id, long revision) { String owner = owner(); access.write(owner, () -> { owned(id); store.delete(id, owner, revision); return null; }); }
    private View append(ResumeStore.Entry e, Document d, ResumeSnapshot s, Contact contact, Design design, String label, String key, String fingerprint, String taskId) {
        return persist(e, appendVersion(e, d, s, contact, design, label, key, fingerprint, taskId));
    }
    private Document appendVersion(ResumeStore.Entry e, Document d, ResumeSnapshot s, Contact contact, Design design, String label, String key, String fingerprint, String taskId) {
        if (d.versions().size() >= 100) throw ResumeException.invalid("此简历已达 100 个版本，请复制后继续。");
        String versionId = UUID.randomUUID().toString();
        var snapshot = new ResumeSnapshot(e.id(), versionId, UUID.randomUUID().toString(), s.language(), s.targetId(), s.targetRevision(), s.profileRevision(), s.sections()); ResumeRules.snapshot(snapshot);
        var versions = new ArrayList<>(d.versions()); versions.add(new Version(versionId, label, Instant.now(), snapshot, contact, design, taskId));
        var receipts = new ArrayList<>(d.receipts()); receipts.add(new Receipt(key, fingerprint, versionId));
        return new Document(d.name(), versionId, List.copyOf(versions), List.copyOf(receipts));
    }
    private View persist(ResumeStore.Entry e, Document d) { return view(store.save(e.id(), e.owner(), e.revision(), mapper.writeValueAsString(d))); }
    private View view(ResumeStore.Entry e) { var d = decode(e); return new View(e.id(), d.name(), d.currentVersionId(), e.revision(), d.versions(), mode()); }
}
