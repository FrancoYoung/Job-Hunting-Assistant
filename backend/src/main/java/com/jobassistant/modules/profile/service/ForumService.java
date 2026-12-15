package com.jobassistant.modules.profile.service;

import com.jobassistant.modules.account.api.AccountApi;
import com.jobassistant.modules.account.api.CurrentUser;
import com.jobassistant.modules.account.api.orchestration.AccountWriteGuard;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("mysql")
@Transactional
public class ForumService {
    public record NewPost(String category, String title, String body) {}
    public record NewComment(String body, UUID replyTo) {}
    public record Post(String id, String category, String title, String body, String author,
                       long createdAt, long count, long likes, boolean liked, boolean saved, boolean canDelete) {}
    public record Comment(String id, String body, String author, long createdAt,
                          boolean isReply, String replyAuthor, boolean canDelete) {}
    public record ThreadView(Post post, List<Comment> comments) {}

    private static final Set<String> CATEGORIES = Set.of("简历交流", "面试经验", "实习校招", "求职问答");
    private static final String POSTS = """
        SELECT p.*, (SELECT COUNT(*) FROM profile_forum_comment c WHERE c.post_id=p.id) AS replies,
            (SELECT COUNT(*) FROM profile_forum_reaction r WHERE r.post_id=p.id AND r.kind='like') AS likes,
            EXISTS(SELECT 1 FROM profile_forum_reaction r WHERE r.post_id=p.id AND r.user_id=? AND r.kind='like') AS liked,
            EXISTS(SELECT 1 FROM profile_forum_reaction r WHERE r.post_id=p.id AND r.user_id=? AND r.kind='save') AS saved
        FROM profile_forum_post p
        """;
    private final JdbcTemplate db;
    private final AccountApi accounts;
    private final AccountWriteGuard guard;

    public ForumService(JdbcTemplate db, AccountApi accounts, AccountWriteGuard guard) {
        this.db = db;
        this.accounts = accounts;
        this.guard = guard;
    }

    private CurrentUser viewer() {
        var user = accounts.currentActor().user();
        if (user == null) throw new ProfileException(HttpStatus.FORBIDDEN, "FORUM_LOGIN", "请登录后访问讨论区。");
        return user;
    }

    private CurrentUser writer() {
        var user = viewer();
        guard.requireActiveUserForWrite(user.userId());
        return user;
    }

    private static boolean allowed(CurrentUser user, String owner) {
        return user.userId().equals(owner) || "ADMIN".equals(user.role());
    }

    private static ProfileException invalid() {
        return new ProfileException(HttpStatus.BAD_REQUEST, "FORUM_INVALID", "请检查分类、内容和长度。");
    }

    private static ProfileException missing() {
        return new ProfileException(HttpStatus.NOT_FOUND, "FORUM_MISSING", "帖子或评论已不存在，请刷新。");
    }

    private static String clean(String value, int max) {
        if (value == null || value.isBlank() || value.length() > max) throw invalid();
        return value.strip();
    }

    private static Post post(ResultSet row, CurrentUser user) throws SQLException {
        return new Post(row.getString("id"), row.getString("category"), row.getString("title"),
            row.getString("body"), row.getString("author_name"), row.getLong("created_at"),
            row.getLong("replies"), row.getLong("likes"), row.getBoolean("liked"), row.getBoolean("saved"),
            allowed(user, row.getString("author_id")));
    }

    @Transactional(readOnly = true)
    public List<Post> list(String category, String q, int page, String view) {
        var user = viewer();
        if ((!category.isEmpty() && !CATEGORIES.contains(category)) || q.length() > 80 || page < 0) throw invalid();
        String filter = switch (view) {
            case "latest", "hot" -> "";
            case "mine" -> " AND author_id=?";
            case "saved" -> " AND EXISTS(SELECT 1 FROM profile_forum_reaction s WHERE s.post_id=p.id AND s.user_id=? AND s.kind='save')";
            case "unanswered" -> " AND NOT EXISTS(SELECT 1 FROM profile_forum_comment c WHERE c.post_id=p.id)";
            default -> throw invalid();
        };
        String order = view.equals("hot")
            ? " ORDER BY (replies * 2 + likes) DESC, created_at DESC, id DESC"
            : " ORDER BY created_at DESC, id DESC";
        var args = new java.util.ArrayList<Object>(List.of(user.userId(), user.userId(), category, category, q.strip(), q.strip()));
        if (view.equals("mine") || view.equals("saved")) args.add(user.userId());
        args.add(page * 10L);
        return db.query("SELECT * FROM (" + POSTS + """
            WHERE (?='' OR p.category=?) AND (LOCATE(LOWER(?),LOWER(p.title))>0 OR LOCATE(LOWER(?),LOWER(p.body))>0)
            """ + filter + ") topics" + order + " LIMIT 11 OFFSET ?", (row, i) -> post(row, user), args.toArray());
    }

    @Transactional(readOnly = true)
    public ThreadView thread(UUID id, int page) {
        var user = viewer();
        if (page < 0) throw invalid();
        var topic = db.query(POSTS + " WHERE p.id=?", (row, i) -> post(row, user), user.userId(), user.userId(), id.toString())
            .stream().findFirst().orElseThrow(ForumService::missing);
        var comments = db.query("""
            SELECT c.*, parent.author_name AS reply_author FROM profile_forum_comment c
            LEFT JOIN profile_forum_comment parent ON parent.id=c.reply_to AND parent.post_id=c.post_id
            WHERE c.post_id=? ORDER BY c.created_at DESC, c.id DESC LIMIT 20 OFFSET ?
            """, (row, i) -> new Comment(row.getString("id"), row.getString("body"),
            row.getString("author_name"), row.getLong("created_at"), row.getString("reply_to") != null,
            row.getString("reply_author"), allowed(user, row.getString("author_id"))), id.toString(), page * 20L);
        return new ThreadView(topic, comments);
    }

    public record Notice(String id, String postId, String title, String author, String excerpt,
                         long createdAt, boolean directReply) {}

    @Transactional(readOnly = true)
    public List<Notice> inbox() {
        String me = viewer().userId();
        return db.query("""
            SELECT c.id, c.post_id, p.title, c.author_name, c.body, c.created_at, parent.author_id
            FROM profile_forum_comment c
            JOIN profile_forum_post p ON p.id=c.post_id
            LEFT JOIN profile_forum_comment parent ON parent.id=c.reply_to AND parent.post_id=p.id
            WHERE c.author_id<>? AND (p.author_id=? OR parent.author_id=?)
            ORDER BY c.created_at DESC, c.id DESC LIMIT 30
            """, (row, i) -> {
                String body = row.getString("body");
                String excerpt = body.codePointCount(0, body.length()) > 80
                    ? body.substring(0, body.offsetByCodePoints(0, 80)) + "…" : body;
                return new Notice(row.getString("id"), row.getString("post_id"), row.getString("title"),
                    row.getString("author_name"), excerpt, row.getLong("created_at"), me.equals(row.getString("author_id")));
            }, me, me, me);
    }

    public String publish(NewPost input) {
        var user = writer();
        if (input.category() == null || !CATEGORIES.contains(input.category())) throw invalid();
        String id = UUID.randomUUID().toString();
        db.update("INSERT INTO profile_forum_post(id,author_id,author_name,category,title,body,created_at) VALUES (?,?,?,?,?,?,?)",
            id, user.userId(), user.username(), input.category(), clean(input.title(), 100),
            clean(input.body(), 4000), System.currentTimeMillis());
        return id;
    }

    private String lockPost(UUID id) {
        return db.queryForList("SELECT author_id FROM profile_forum_post WHERE id=? FOR UPDATE",
            String.class, id.toString()).stream().findFirst().orElseThrow(ForumService::missing);
    }

    private String lockComment(UUID postId, UUID id) {
        return db.queryForList("SELECT author_id FROM profile_forum_comment WHERE post_id=? AND id=? FOR UPDATE",
            String.class, postId.toString(), id.toString()).stream().findFirst().orElseThrow(ForumService::missing);
    }

    public void comment(UUID postId, NewComment input) {
        var user = writer();
        lockPost(postId);
        if (input.replyTo() != null) lockComment(postId, input.replyTo());
        db.update("INSERT INTO profile_forum_comment(id,post_id,reply_to,author_id,author_name,body,created_at) VALUES (?,?,?,?,?,?,?)",
            UUID.randomUUID().toString(), postId.toString(), input.replyTo() == null ? null : input.replyTo().toString(),
            user.userId(), user.username(), clean(input.body(), 1000), System.currentTimeMillis());
    }

    public void remove(UUID postId, UUID commentId) {
        var user = writer();
        String owner = lockPost(postId);
        if (commentId != null) owner = lockComment(postId, commentId);
        if (!allowed(user, owner)) throw new ProfileException(HttpStatus.FORBIDDEN, "FORUM_PERMISSION", "无权删除此内容。");
        if (commentId == null) db.update("DELETE FROM profile_forum_post WHERE id=?", postId.toString());
        else db.update("DELETE FROM profile_forum_comment WHERE id=?", commentId.toString());
    }

    public void react(UUID postId, String kind, boolean enabled) {
        var user = writer();
        if (!Set.of("like", "save").contains(kind)) throw invalid();
        lockPost(postId);
        Object[] args = {postId.toString(), kind, user.userId()};
        String where = " FROM profile_forum_reaction WHERE post_id=? AND kind=? AND user_id=?";
        if (!enabled) {
            db.update("DELETE" + where, args);
        } else if (db.queryForList("SELECT 1" + where + " FOR UPDATE", Integer.class, args).isEmpty()) {
            db.update("INSERT INTO profile_forum_reaction(post_id,kind,user_id) VALUES (?,?,?)", args);
        }
    }

    void deleteByAuthor(String userId) {
        db.update("DELETE FROM profile_forum_reaction WHERE user_id=?", userId);
        db.update("DELETE FROM profile_forum_post WHERE author_id=?", userId);
        db.update("DELETE FROM profile_forum_comment WHERE author_id=?", userId);
    }
}
