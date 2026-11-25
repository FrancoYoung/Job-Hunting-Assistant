package com.jobassistant.modules.aitools;

import com.jobassistant.modules.account.api.AccountApi;
import com.jobassistant.modules.account.api.CurrentUser;
import com.jobassistant.modules.aitools.api.CopilotModels.*;
import com.jobassistant.modules.aitools.service.ChatService;
import com.jobassistant.modules.aitools.service.DeepSeekClient;
import com.jobassistant.modules.aitools.service.FactCheckService;
import com.jobassistant.modules.jobs.api.JobsApi;
import com.jobassistant.modules.profile.api.ProfileApi;
import com.jobassistant.modules.profile.api.ProfileSnapshot;
import com.jobassistant.modules.resume.api.ResumeApi;
import com.jobassistant.modules.resume.api.ResumeSnapshot;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class AgentContentLimitsTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final DeepSeekClient ai = mock(DeepSeekClient.class);
    private final FactCheckService checker = mock(FactCheckService.class);
    private final ResumeApi resumes = mock(ResumeApi.class);
    private final ProfileApi profiles = mock(ProfileApi.class);
    private final AccountApi accounts = mock(AccountApi.class);
    private final ChatService chat = new ChatService(ai, checker, mapper, resumes, profiles, accounts, mock(JobsApi.class));
    private static final String OWNER = "USER:alice";
    private static final ProfileSnapshot.Fact USED = new ProfileSnapshot.Fact("used", "PROJECT", "完成接口联调。", true);

    private Conversation start(List<ResumeSnapshot.Section> sections, List<ProfileSnapshot.Fact> facts) {
        var snapshot = new ResumeSnapshot("resume", "version", "r1", "zh-CN", "", "", "1", sections);
        when(accounts.currentUser()).thenReturn(new CurrentUser("alice", "alice", "STUDENT"));
        when(resumes.getSnapshot("resume", "version")).thenReturn(snapshot);
        when(resumes.getCurrentSnapshot("resume")).thenReturn(snapshot);
        when(profiles.getConfirmedSnapshot("alice")).thenReturn(new ProfileSnapshot("profile", "1", facts));
        return chat.start(OWNER, new Start("resume", "version", null, null, false, true, false, null));
    }

    @Test void formalResumeAcceptsWorkspaceInputsAndSendsBoundedRelevantFacts() {
        var facts = new ArrayList<ProfileSnapshot.Fact>();
        facts.add(new ProfileSnapshot.Fact("long", "CAMPUS", "活动".repeat(5_000), true));
        for (int i = 0; i < 105; i++) {
            facts.add(new ProfileSnapshot.Fact("unrelated-" + i, "HONOR", "荣誉材料".repeat(200), true));
        }
        // The linked fact comes after every unrelated fact in profile order.
        facts.add(USED);
        var section = new ResumeSnapshot.Section("selected", "题".repeat(101), "完成接口联调。", List.of(USED.factId()));
        var session = start(List.of(section), facts);
        assertThat(session.base().sections()).containsExactly(section);

        when(ai.complete(anyList())).thenReturn(mapper.readTree("{\"reply\":\"已读取。\"}"));
        chat.message(OWNER, session.id(), new Message("discussion", "请看看当前简历的措辞。"));
        ArgumentCaptor<List<Map<String, String>>> capture = ArgumentCaptor.captor();
        verify(ai).complete(capture.capture());
        String input = capture.getValue().get(1).get("content");
        var context = mapper.readTree(input.substring(input.indexOf('{')));
        var sentFacts = context.path("confirmedFacts");
        assertThat(sentFacts.isArray()).isTrue();
        var ids = new ArrayList<String>();
        int total = 0;
        for (var fact : sentFacts) {
            ids.add(fact.path("factId").asText());
            var text = fact.path("originalText").asText();
            assertThat(text.length()).isBetween(1, 4_000);
            if (USED.factId().equals(fact.path("factId").asText())) assertThat(text).contains(USED.originalText());
            total += text.length();
        }
        assertThat(ids).contains(USED.factId()).doesNotHaveDuplicates().hasSizeLessThanOrEqualTo(41);
        assertThat(total).isLessThanOrEqualTo(24_000);
    }

    private Conversation finishWithLastSectionLength(int length) {
        // Four unchanged sections each occupy 6,000 characters including their one-character title.
        var sections = new ArrayList<ResumeSnapshot.Section>();
        for (int i = 0; i < 4; i++) {
            sections.add(new ResumeSnapshot.Section("section" + i, "段", "文".repeat(5_999), List.of(USED.factId())));
        }
        sections.add(new ResumeSnapshot.Section("last", "末", "草稿", List.of(USED.factId())));
        var session = start(sections, List.of(USED));
        var edit = Map.of("sectionId", "last", "content", "修".repeat(length), "factIds", List.of(USED.factId()), "reason", "调整措辞");
        var suggestion = mapper.valueToTree(Map.of("requirements", List.of("润色"), "conflicts", List.of(), "edits", List.of(edit)));
        when(ai.complete(anyList())).thenReturn(mapper.readTree("{\"reply\":\"可以调整。\"}"), suggestion);
        chat.message(OWNER, session.id(), new Message("discuss", "请润色末段。"));
        return chat.finish(OWNER, session.id());
    }

    @Test void titleAndBodyExactlyAtWorkspaceLimitCanProduceReadyCandidate() {
        var check = new Check("last", "SUPPORTED", List.of(USED.factId()), "符合资料", List.of(new Evidence(USED.factId(), USED.originalText())));
        when(checker.check(any(), anyList())).thenReturn(List.of(check));
        var result = finishWithLastSectionLength(5_999).result();
        assertThat(result.status()).isEqualTo("READY");
        assertThat(result.proposal().candidate().sections().stream().mapToInt(s -> s.title().length() + s.content().length()).sum())
            .isEqualTo(30_000);
        verify(checker).check(any(), anyList());
    }

    @Test void titleAndBodyOneCharacterOverLimitNeverReachIndependentAudit() {
        var result = finishWithLastSectionLength(6_000).result();
        assertThat(result.status()).isEqualTo("BLOCKED");
        assertThat(result.proposal().candidate()).isNull();
        verifyNoInteractions(checker);
    }
}
