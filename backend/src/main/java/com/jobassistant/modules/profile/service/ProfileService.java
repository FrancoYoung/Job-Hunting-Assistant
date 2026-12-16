package com.jobassistant.modules.profile.service;

import org.springframework.stereotype.Service;
import com.jobassistant.modules.profile.api.ProfileApi;
import com.jobassistant.modules.profile.api.ProfileSnapshot;
import com.jobassistant.modules.profile.api.ProfileDocument;
import com.jobassistant.modules.profile.api.ProfileCheck;
import com.jobassistant.modules.profile.api.ConfirmedProfile;
import com.jobassistant.modules.profile.api.ProfileAnswerSync;
import com.jobassistant.modules.profile.repository.ProfileRepository;
import com.jobassistant.modules.account.api.AccountApi;
import com.jobassistant.modules.account.api.orchestration.AccountWriteGuard;
import org.springframework.transaction.annotation.Transactional;
import jakarta.validation.Validator;
import org.springframework.http.HttpStatus;
import java.time.LocalDate;
import java.util.*;

/** Owner B: verified account identity, revision control and confirmed-only snapshots. */
@Service
public class ProfileService implements ProfileApi {
    private final AccountApi accounts;
    private final ProfileRepository repository;
    private final Validator validator;
    private final AccountWriteGuard writes;
    public ProfileService(AccountApi accounts, ProfileRepository repository, Validator validator, AccountWriteGuard writes) {
        this.accounts = accounts; this.repository = repository; this.validator = validator; this.writes = writes;
    }

    public String ownerId() {
        var user = accounts.currentUser();
        if (user == null || user.userId() == null || user.userId().isBlank())
            throw new ProfileException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "请先登录。");
        return user.userId();
    }

    public ProfileDocument history(long revision) {
        return repository.findRevision(ownerId(), revision).orElseThrow(() ->
            new ProfileException(org.springframework.http.HttpStatus.NOT_FOUND, "PROFILE_HISTORY", "该历史版本已不存在。"));
    }

    public ProfileDocument read() { return repository.find(ownerId()).orElseGet(ProfileDocument::empty); }

    @Transactional
    public ProfileDocument save(ProfileDocument draft, long expectedRevision) {
        validate(draft);
        String owner = requireWritableOwner();
        var current = repository.find(owner);
        if (expectedRevision < 0 || current.map(ProfileDocument::revision).orElse(0L) != expectedRevision)
            throw ProfileException.conflict();
        var saved = new ProfileDocument(current.map(ProfileDocument::profileId).orElseGet(() -> UUID.randomUUID().toString()),
            expectedRevision + 1, draft.basics(), List.copyOf(draft.experiences()), draft.preferences(),
            current.map(ProfileDocument::migrationKeys).orElse(List.of()));
        return repository.save(owner, expectedRevision, saved);
    }

    public void validate(ProfileDocument draft) {
        if (draft == null || !validator.validate(draft).isEmpty()) invalid("字段格式无效或内容超过长度限制。");
        var ids = new HashSet<String>();
        for (var entry : draft.experiences()) {
            if (!ids.add(entry.factId())) invalid("经历标识不可重复。");
            if (entry.module() == ProfileDocument.Module.CUSTOM && entry.customModule().isBlank()) invalid("请填写自定义模块名称。");
            if (!entry.startDate().isBlank() && !entry.endDate().isBlank() && entry.startDate().compareTo(entry.endDate()) > 0)
                invalid("结束时间不能早于开始时间。");
        }
        var basic = draft.basics();
        if (!basic.email().isBlank() && !basic.email().matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) invalid("邮箱格式无效。");
        if (draft.preferences().availableFrom() != null) {
            try { LocalDate.parse(draft.preferences().availableFrom()); }
            catch (java.time.format.DateTimeParseException ex) { invalid("到岗日期无效。"); }
        }
    }

    private void invalid(String message) { throw new ProfileException(HttpStatus.BAD_REQUEST, "PROFILE_INVALID", message); }

    public ProfileCheck check() { return ProfileCheck.inspect(read()); }

    @Override @Transactional
    public ProfileAnswerSync.Result supplementAnswers(String userId, String profileId, long expectedRevision,
                                                       List<ProfileAnswerSync.Answer> answers) {
        requireOwner(userId); String owner = requireWritableOwner();
        var current = repository.find(owner).orElseThrow(ProfileException::conflict);
        if (!current.profileId().equals(profileId)) throw ProfileException.conflict();
        if (answers == null || answers.isEmpty() || answers.size() > 3) invalid("每轮只能同步 1–3 条明确回答。");
        if (current.revision() != expectedRevision) {
            var repeated = answers.stream().map(answer -> existingAnswerFactId(current, answer).orElse(null)).toList();
            if (repeated.stream().noneMatch(Objects::isNull) && new HashSet<>(repeated).size() == repeated.size())
                return new ProfileAnswerSync.Result(snapshot(current), confirmedDetails(current), repeated);
            throw ProfileException.conflict();
        }
        var entries = new ArrayList<>(current.experiences()); var written = new ArrayList<String>(); var ids = new HashSet<String>();
        for (var answer : answers) {
            if (answer == null || answer.id() == null || !ids.add(answer.id()) || answer.id().length() > 100
                    || answer.conversationId() == null || answer.conversationId().isBlank() || answer.conversationId().length() > 100
                    || answer.question() == null || answer.question().isBlank() || answer.question().length() > 500
                    || answer.answer() == null || answer.answer().isBlank() || answer.answer().length() > 400) invalid("回答及来源格式无效。");
            var trace = new ProfileDocument.AnswerSource(answer.id(), answer.conversationId(), answer.question(), answer.answer());
            var prior = entries.stream().filter(e -> e.source().answers().stream().anyMatch(t -> t.id().equals(answer.id()))).findFirst();
            if (prior.isPresent()) {
                if (prior.get().source().answers().stream().noneMatch(trace::equals)) throw ProfileException.conflict();
                written.add(prior.get().factId()); continue;
            }
            if (answer.factId() == null || answer.factId().isBlank()) {
                String factId = UUID.nameUUIDFromBytes(("ai-answer:" + owner + ":" + answer.id()).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
                if (entries.stream().anyMatch(e -> e.factId().equals(factId))) throw ProfileException.conflict();
                String title = "问答补充：" + answer.question().substring(0, Math.min(90, answer.question().length()));
                entries.add(new ProfileDocument.Experience(factId, ProfileDocument.Module.CUSTOM, "对话补充", title, "", "", "",
                    answer.answer(), true, ProfileDocument.Mastery.UNSPECIFIED,
                    new ProfileDocument.Source(ProfileDocument.Origin.MANUAL, "", null, List.of(trace))));
                written.add(factId);
            } else {
                int index = -1; for (int i = 0; i < entries.size(); i++) if (entries.get(i).factId().equals(answer.factId())) index = i;
                if (index < 0) invalid("回答关联的经历不存在，请重新核对。");
                var old = entries.get(index);
                if (!old.confirmed() || old.module() == ProfileDocument.Module.SKILL && old.mastery() == ProfileDocument.Mastery.NOT_MASTERED)
                    invalid("不能通过问答自动确认未核对的经历或改变未掌握的技能状态。");
                var traces = new ArrayList<>(old.source().answers()); traces.add(trace);
                if (traces.size() > 50) traces.removeFirst();
                String text = old.originalText() + "\n\n补充（" + answer.question() + "）：\n" + answer.answer();
                entries.set(index, new ProfileDocument.Experience(old.factId(), old.module(), old.customModule(), old.title(), old.organization(),
                    old.startDate(), old.endDate(), text, true, old.mastery(),
                    new ProfileDocument.Source(old.source().origin(), old.source().excerpt(), old.source().importId(), traces)));
                written.add(old.factId());
            }
        }
        var saved = save(new ProfileDocument(current.profileId(), current.revision(), current.basics(), entries, current.preferences(), current.migrationKeys()), expectedRevision);
        return new ProfileAnswerSync.Result(snapshot(saved), confirmedDetails(saved), List.copyOf(written));
    }

    private Optional<String> existingAnswerFactId(ProfileDocument current, ProfileAnswerSync.Answer answer) {
        if (answer == null || answer.id() == null || answer.id().isBlank() || answer.conversationId() == null || answer.conversationId().isBlank()
                || answer.question() == null || answer.question().isBlank() || answer.answer() == null || answer.answer().isBlank()) return Optional.empty();
        var trace = new ProfileDocument.AnswerSource(answer.id(), answer.conversationId(), answer.question(), answer.answer());
        return current.experiences().stream().filter(entry -> entry.source().answers().stream().anyMatch(trace::equals))
            .map(ProfileDocument.Experience::factId).findFirst();
    }

    @Override
    public ProfileSnapshot getSnapshotAt(String userId, long revision) {
        requireOwner(userId);
        return snapshot(repository.findRevision(userId, revision).orElseThrow(() ->
            new ProfileException(HttpStatus.NOT_FOUND, "PROFILE_REVISION_NOT_FOUND", "档案修订不存在。")));
    }

    @Override
    public ProfileSnapshot getConfirmedSnapshot(String userId) {
        requireOwner(userId);
        return snapshot(repository.find(userId).orElseThrow(() ->
            new ProfileException(HttpStatus.NOT_FOUND, "PROFILE_NOT_FOUND", "尚未保存个人资料。")));
    }

    @Override
    public ProfileDocument.Preferences getConfirmedPreferences(String userId) {
        requireOwner(userId);
        var preferences = read().preferences();
        return preferences.confirmed() ? preferences : ProfileDocument.empty().preferences();
    }

    private void requireOwner(String userId) {
        if (!ownerId().equals(userId)) throw new ProfileException(HttpStatus.FORBIDDEN, "PROFILE_FORBIDDEN", "不能访问其他用户的资料。");
    }

    @Override
    public ConfirmedProfile getConfirmedDetails(String userId) {
        requireOwner(userId);
        return confirmedDetails(repository.find(userId).orElseThrow(() ->
            new ProfileException(HttpStatus.NOT_FOUND, "PROFILE_NOT_FOUND", "尚未保存个人资料。")));
    }
    @Override
    public ConfirmedProfile getConfirmedDetailsAt(String userId, long revision) {
        requireOwner(userId);
        return confirmedDetails(repository.findRevision(userId, revision).orElseThrow(() ->
            new ProfileException(HttpStatus.NOT_FOUND, "PROFILE_REVISION_NOT_FOUND", "档案修订不存在。")));
    }
    private ConfirmedProfile confirmedDetails(ProfileDocument document) {
        var empty = ProfileDocument.empty();
        return new ConfirmedProfile(document.profileId(), Long.toString(document.revision()),
            document.basics().confirmed() ? document.basics() : empty.basics(),
            document.experiences().stream().filter(ProfileDocument.Experience::confirmed).toList(),
            document.preferences().confirmed() ? document.preferences() : empty.preferences(), ProfileCheck.inspect(document));
    }

    public ProfileSnapshot snapshot(ProfileDocument document) {
        var facts = new ArrayList<ProfileSnapshot.Fact>();
        var basic = document.basics();
        if (basic.confirmed()) {
            addBasic(facts, document.profileId(), "name", basic.name());
            addBasic(facts, document.profileId(), "phone", basic.phone());
            addBasic(facts, document.profileId(), "email", basic.email());
            addBasic(facts, document.profileId(), "city", basic.city());
        }
        for (var entry : document.experiences()) {
            if (!entry.confirmed()) continue;
            String text = String.join("\n", List.of(entry.title(), entry.organization(), entry.startDate(), entry.endDate(), entry.originalText()));
            // Skill mastery remains explicit. Absence is never interpreted as inability.
            if (entry.module() == ProfileDocument.Module.SKILL) text += "\nmastery=" + entry.mastery();
            facts.add(new ProfileSnapshot.Fact(entry.factId(), entry.module() == ProfileDocument.Module.CUSTOM ? entry.customModule() : entry.module().name(), text, true));
        }
        return new ProfileSnapshot(document.profileId(), Long.toString(document.revision()), List.copyOf(facts));
    }
    private void addBasic(List<ProfileSnapshot.Fact> facts, String id, String field, String value) {
        if (!value.isBlank()) facts.add(new ProfileSnapshot.Fact(id + ":" + field, "BASIC", field + "=" + value, true));
    }

    /** Caller must already be in the write transaction, before reading or locking B rows. */
    public String requireWritableOwner() { String owner = ownerId(); writes.requireActiveUserForWrite(owner); return owner; }

    @Transactional
    public void deleteOwnProfile() { repository.delete(requireWritableOwner()); }
}
