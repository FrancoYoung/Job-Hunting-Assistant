package com.jobassistant.modules.profile;

import com.jobassistant.modules.account.api.*;
import com.jobassistant.modules.account.api.orchestration.*;
import com.jobassistant.modules.profile.continuation.ProfileContinuationService;
import com.jobassistant.modules.profile.repository.PdfOriginalRepository;
import com.jobassistant.modules.profile.repository.ProfileRepository;
import com.jobassistant.modules.profile.service.ProfileAccountDeletionParticipant;
import org.springframework.beans.factory.ObjectProvider;
import java.time.Instant;
import com.jobassistant.modules.profile.service.ForumService;
import com.jobassistant.modules.profile.service.ProfileException;
import java.util.UUID;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ForumTest {
    private final AccountApi accounts = mock(AccountApi.class);
    private final AccountWriteGuard guard = mock(AccountWriteGuard.class);

    private void login(String id, String role) {
        when(accounts.currentActor()).thenReturn(CurrentActor.forUser(new CurrentUser(id, id, role)));
    }

    @Test void discussionLifecycle() {
        var source = new DriverManagerDataSource("jdbc:h2:mem:forum;MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        new ResourceDatabasePopulator(new ClassPathResource("db/migration/profile/V202612151400002__profile_forum.sql"),
            new ClassPathResource("db/migration/profile/V202612151415002__profile_forum_reaction.sql"),
            new ClassPathResource("db/migration/profile/V202612161200002__profile_comment_reaction.sql"),
            new ClassPathResource("db/migration/profile/V202612161930002__profile_community_management.sql")).execute(source);
        var forum = new ForumService(new JdbcTemplate(source), accounts, guard);
        var input = new ForumService.NewPost("简历交流", "Java 项目", "如何介绍项目？");
        when(accounts.currentActor()).thenReturn(CurrentActor.anonymous());
        assertThrows(ProfileException.class, () -> forum.publish(input));
        login("alice", "STUDENT");
        assertThrows(ProfileException.class, () -> forum.publish(new ForumService.NewPost("简历交流", "  ", "内容")));
        var post = UUID.fromString(forum.publish(input));
        var other = UUID.fromString(forum.publish(new ForumService.NewPost("面试经验", "其他", "分享")));
        assertEquals(1, forum.list("简历交流", "java", 0, "latest").size());
        login("bob", "STUDENT");
        forum.comment(post, new ForumService.NewComment("介绍自己的贡献", null));
        verify(guard).requireActiveUserForWrite("bob");
        forum.react(post, "like", true);
        forum.react(post, "like", true);
        forum.react(post, "save", true);
        assertEquals(1, forum.thread(post, 0).post().likes());
        assertTrue(forum.thread(post, 0).post().liked());
        assertEquals(post.toString(), forum.list("", "", 0, "saved").getFirst().id());
        assertEquals(post.toString(), forum.list("", "", 0, "hot").getFirst().id());
        assertEquals(other.toString(), forum.list("", "", 0, "unanswered").getFirst().id());
        assertTrue(forum.list("", "", 0, "mine").isEmpty());
        forum.react(post, "like", false);
        assertEquals(0, forum.thread(post, 0).post().likes());
        var parent = UUID.fromString(forum.thread(post, 0).groups().getFirst().root().id());
        assertThrows(ProfileException.class, () -> forum.remove(post, null));
        login("alice", "STUDENT");
        assertThrows(ProfileException.class, () -> forum.remove(post, parent));
        assertTrue(forum.list("", "", 0, "saved").isEmpty());
        assertEquals(1, forum.inbox().size());
        assertEquals("bob", forum.inbox().getFirst().author());
        forum.reactComment(post, parent, "like", true);
        forum.reactComment(post, parent, "like", true);
        forum.reactComment(post, parent, "save", true);
        assertEquals(1, forum.savedComments(0).getFirst().likes());
        assertThrows(ProfileException.class, () -> forum.reactComment(other, parent, "like", true));
        assertFalse(forum.inbox().getFirst().seen());
        forum.markSeen(List.of(parent));
        forum.markSeen(List.of(parent));
        assertTrue(forum.inbox().getFirst().seen());
        var complaint = new ForumService.ReportRequest(parent, "广告");
        forum.report(post, complaint);
        assertThrows(ProfileException.class, () -> forum.report(post, complaint));
        assertThrows(ProfileException.class, () -> forum.reports());
        var reply = new ForumService.NewComment("谢谢！", parent);
        assertThrows(ProfileException.class, () -> forum.comment(other, reply));
        forum.comment(post, reply);
        assertTrue(forum.thread(post, 0).groups().getFirst().replies().stream().anyMatch(c -> "bob".equals(c.replyAuthor())));
        login("bob", "STUDENT");
        assertEquals(1, forum.inbox().size());
        assertTrue(forum.inbox().getFirst().directReply());
        assertFalse(forum.inbox().getFirst().seen());
        assertEquals(1, forum.activity().receivedLikes());
        assertEquals(1, forum.activity().comments());
        assertTrue(forum.savedComments(0).isEmpty());
        assertFalse(forum.thread(post, 0).groups().getFirst().root().liked());
        for (int i = 0; i < 11; i++) forum.comment(post, reply);
        assertEquals(2, forum.thread(post, 0).groups().getFirst().replies().size());
        assertTrue(forum.thread(post, 0, parent).hasMore());
        assertEquals(2, forum.thread(post, 1, parent).groups().getFirst().replies().size());
        var last = forum.thread(post, 1, parent).groups().getFirst().replies().getLast();
        var nested = UUID.fromString(last.id());
        assertEquals(last.id(), forum.thread(post, 0, nested).groups().getFirst().replies().getFirst().id());
        forum.reactComment(post, nested, "save", true);
        forum.reactComment(post, nested, "save", false);
        assertTrue(forum.savedComments(0).isEmpty());
        login("admin", "ADMIN");
        assertTrue(forum.inbox().isEmpty());
        assertEquals("广告", forum.reports().getFirst().reason());
        forum.dismiss(UUID.fromString(forum.reports().getFirst().id()));
        assertTrue(forum.reports().isEmpty());
        forum.remove(post, parent);
        login("bob", "STUDENT");
        assertTrue(forum.inbox().isEmpty());
        login("admin", "ADMIN");
        assertNull(forum.thread(post, 0).groups().getFirst().root().replyAuthor());
        forum.remove(post, null);
        assertThrows(ProfileException.class, () -> forum.thread(post, 0));
        assertEquals(1, forum.list("", "", 0, "latest").size());

        login("bob", "STUDENT");
        forum.react(other, "like", true);
        var own = UUID.fromString(forum.publish(input));
        forum.comment(other, new ForumService.NewComment("Bob 的建议", null));
        var authority = mock(AccountDeletionAuthority.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<ProfileContinuationService> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(mock(ProfileContinuationService.class));
        var participant = new ProfileAccountDeletionParticipant(authority, mock(ProfileRepository.class),
            mock(PdfOriginalRepository.class), provider, forum);
        var grant = new DeletionTaskContext.Issuer().issue("task", "bob", "profile", DeletionPhase.CLEANUP,
            "lease", 1, Instant.now().plusSeconds(60));
        participant.cleanup(grant);
        participant.cleanup(grant);
        login("alice", "STUDENT");
        assertThrows(ProfileException.class, () -> forum.thread(own, 0));
        assertEquals(0, forum.thread(other, 0).post().count());
        assertEquals(0, forum.thread(other, 0).post().likes());
    }
}
