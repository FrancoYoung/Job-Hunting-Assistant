package com.jobassistant.modules.profile.service;

import com.jobassistant.modules.account.api.AccountApi;
import com.jobassistant.modules.account.api.CurrentUser;
import com.jobassistant.modules.account.api.orchestration.AccountWriteGuard;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.HashMap;
import java.util.Collections;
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
                          boolean isReply, String replyAuthor, boolean canDelete, long likes, boolean liked, boolean saved, String postId, String postTitle) {}
    public record Discussion(Comment root, List<Comment> replies, int total) {}
    public record ThreadView(Post post, List<Discussion> groups, boolean hasMore) {}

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

    private static final String COMMENTS = """
        SELECT c.*, p.title, parent.author_name AS reply_author,
            (SELECT COUNT(*) FROM profile_comment_reaction r WHERE r.comment_id=c.id AND r.kind='like') AS likes,
            EXISTS(SELECT 1 FROM profile_comment_reaction r WHERE r.comment_id=c.id AND r.kind='like' AND r.user_id=?) AS liked,
            EXISTS(SELECT 1 FROM profile_comment_reaction r WHERE r.comment_id=c.id AND r.kind='save' AND r.user_id=?) AS saved
        FROM profile_forum_comment c JOIN profile_forum_post p ON p.id=c.post_id
        LEFT JOIN profile_forum_comment parent ON parent.id=c.reply_to AND parent.post_id=c.post_id
        """;

    private Comment readComment(ResultSet row, CurrentUser user) throws SQLException {
        return new Comment(row.getString("id"), row.getString("body"), row.getString("author_name"),
            row.getLong("created_at"), row.getString("reply_to") != null, row.getString("reply_author"),
            allowed(user, row.getString("author_id")), row.getLong("likes"), row.getBoolean("liked"),
            row.getBoolean("saved"), row.getString("post_id"), row.getString("title"));
    }

    @Transactional(readOnly = true)
    public List<Comment> savedComments(int page) {
        if (page < 0) throw invalid();
        var user = viewer();
        return db.query(COMMENTS + """
            JOIN profile_comment_reaction bookmark ON bookmark.comment_id=c.id
            WHERE bookmark.user_id=? AND bookmark.kind='save'
            ORDER BY bookmark.created_at DESC, c.id DESC LIMIT 11 OFFSET ?
            """, (row, i) -> readComment(row, user), user.userId(), user.userId(), user.userId(), page * 10L);
    }

    public ThreadView thread(UUID id, int page) { return thread(id, page, null); }

    // Resolve old and new reply chains before paging. Only fetch bodies for the visible groups.
    @Transactional(readOnly = true)
    public ThreadView thread(UUID id, int page, UUID focus) {
        var user = viewer();
        if (page < 0) throw invalid();
        var topic = db.query(POSTS + " WHERE p.id=?", (row, i) -> post(row, user), user.userId(), user.userId(), id.toString())
            .stream().findFirst().orElseThrow(ForumService::missing);
        var parents = new LinkedHashMap<String,String>();
        db.query("SELECT id,reply_to FROM profile_forum_comment WHERE post_id=? ORDER BY created_at DESC,id DESC",
            row -> { parents.put(row.getString(1), row.getString(2)); }, id.toString());
        var roots = new HashMap<String,String>();
        var groups = new LinkedHashMap<String,List<String>>();
        for (String key : parents.keySet()) {
            String root = key;
            var path = new ArrayList<String>();
            while (!roots.containsKey(root) && parents.containsKey(parents.get(root))) {
                path.add(root);
                if (path.size() > parents.size()) throw invalid();
                root = parents.get(root);
            }
            root = roots.getOrDefault(root, root);
            for (String part : path) roots.put(part, root);
            roots.put(key, root);
            var replies = groups.computeIfAbsent(root, ignored -> new ArrayList<>());
            if (!root.equals(key)) replies.add(key);
        }
        String target = focus == null ? null : roots.get(focus.toString());
        if (focus != null && target == null) throw missing();
        // A bookmarked reply may otherwise be many pages deep.
        if (target != null && !target.equals(focus.toString())) {
            var replies = groups.get(target);
            replies.remove(focus.toString());
            replies.addFirst(focus.toString());
        }
        var keys = target == null ? groups.keySet().stream().skip(page * 10L).limit(10).toList() : List.of(target);
        var visible = new LinkedHashMap<String,List<String>>();
        var args = new ArrayList<Object>(List.of(user.userId(), user.userId()));
        for (String key : keys) {
            var replies = groups.get(key).stream().skip(target == null ? 0 : page * 10L).limit(target == null ? 2 : 10).toList();
            visible.put(key, replies);
            args.add(key);
            args.addAll(replies);
        }
        var items = new HashMap<String,Comment>();
        if (!keys.isEmpty()) {
            String markers = String.join(",", Collections.nCopies(args.size() - 2, "?"));
            db.query(COMMENTS + " WHERE c.id IN (" + markers + ")", row -> {
                var comment = readComment(row, user);
                items.put(comment.id(), comment);
            }, args.toArray());
        }
        var result = keys.stream().map(key -> new Discussion(items.get(key),
            visible.get(key).stream().map(items::get).toList(), groups.get(key).size())).toList();
        return new ThreadView(topic, result, (page + 1L) * 10 < (target == null ? groups.size() : groups.get(target).size()));
    }

    public record Notice(String id, String postId, String title, String author, String excerpt,
                         long createdAt, boolean directReply, boolean seen) {}

    @Transactional(readOnly = true)
    public List<Notice> inbox() {
        String me = viewer().userId();
        return db.query("""
            SELECT c.id, c.post_id, p.title, c.author_name, c.body, c.created_at, parent.author_id,
                EXISTS(SELECT 1 FROM profile_forum_seen s WHERE s.comment_id=c.id AND s.user_id=?) AS is_seen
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
                    row.getString("author_name"), excerpt, row.getLong("created_at"), me.equals(row.getString("author_id")), row.getBoolean("is_seen"));
            }, me, me, me, me);
    }

    public void markSeen(List<UUID> ids) {
        var me = writer();
        if (ids == null || ids.size() > 30 || ids.stream().anyMatch(java.util.Objects::isNull)) throw invalid();
        for (var id : ids.stream().distinct().sorted().toList()) {
            db.update("""
                INSERT INTO profile_forum_seen(user_id,comment_id)
                SELECT ?,c.id FROM profile_forum_comment c
                JOIN profile_forum_post p ON p.id=c.post_id
                LEFT JOIN profile_forum_comment parent ON parent.id=c.reply_to AND parent.post_id=p.id
                WHERE c.id=? AND c.author_id<>? AND (p.author_id=? OR parent.author_id=?)
                AND NOT EXISTS(SELECT 1 FROM profile_forum_seen s WHERE s.user_id=? AND s.comment_id=c.id)
                """, me.userId(), id.toString(), me.userId(), me.userId(), me.userId(), me.userId());
        }
    }

    public record Activity(long posts, long comments, long receivedLikes, List<Comment> recent) {}

    @Transactional(readOnly = true)
    public Activity activity() {
        var user = viewer();
        String id = user.userId();
        long posts = db.queryForObject("SELECT COUNT(*) FROM profile_forum_post WHERE author_id=?", Long.class, id);
        long comments = db.queryForObject("SELECT COUNT(*) FROM profile_forum_comment WHERE author_id=?", Long.class, id);
        long likes = db.queryForObject("""
            SELECT (SELECT COUNT(*) FROM profile_forum_reaction r JOIN profile_forum_post p ON p.id=r.post_id
                    WHERE p.author_id=? AND r.kind='like' AND r.user_id<>?)
                 + (SELECT COUNT(*) FROM profile_comment_reaction r JOIN profile_forum_comment c ON c.id=r.comment_id
                    WHERE c.author_id=? AND r.kind='like' AND r.user_id<>?)
            """, Long.class, id, id, id, id);
        var recent = db.query(COMMENTS + " WHERE c.author_id=? ORDER BY c.created_at DESC,c.id DESC LIMIT 10",
            (row, i) -> readComment(row, user), id, id, id);
        return new Activity(posts, comments, likes, recent);
    }

    public record ReportRequest(UUID commentId, String reason) {}
    public record Report(String id, String postId, String commentId, String title, String body, String reason, long createdAt) {}

    public void report(UUID postId, ReportRequest input) {
        String reporter = writer().userId();
        lockPost(postId);
        UUID comment = input.commentId();
        if (comment != null) lockComment(postId, comment);
        String target = (comment == null ? postId : comment).toString();
        String reason = clean(input.reason(), 200);
        if (!db.queryForList("SELECT id FROM profile_forum_report WHERE reporter=? AND target_id=? FOR UPDATE",
                String.class, reporter, target).isEmpty())
            throw new ProfileException(HttpStatus.CONFLICT, "ALREADY_REPORTED", "该举报正在处理中。");
        db.update("INSERT INTO profile_forum_report(id,reporter,post_id,comment_id,target_id,reason,created_at) VALUES(?,?,?,?,?,?,?)",
            UUID.randomUUID().toString(), reporter, postId.toString(), comment == null ? null : target, target, reason, System.currentTimeMillis());
    }

    private void admin(CurrentUser user) {
        if (!"ADMIN".equals(user.role())) throw new ProfileException(HttpStatus.FORBIDDEN, "FORUM_ADMIN", "仅管理员可处理举报。");
    }

    @Transactional(readOnly = true)
    public List<Report> reports() {
        admin(viewer());
        return db.query("""
            SELECT r.*,p.title,COALESCE(c.body,p.body) AS content FROM profile_forum_report r
            JOIN profile_forum_post p ON p.id=r.post_id LEFT JOIN profile_forum_comment c ON c.id=r.comment_id
            ORDER BY r.created_at,r.id LIMIT 30
            """, (row,i) -> new Report(row.getString("id"), row.getString("post_id"), row.getString("comment_id"),
                row.getString("title"), row.getString("content"), row.getString("reason"), row.getLong("created_at")));
    }

    public void dismiss(UUID id) {
        admin(writer());
        db.update("DELETE FROM profile_forum_report WHERE id=?", id.toString());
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

    public void reactComment(UUID postId, UUID commentId, String kind, boolean enabled) {
        var user = writer();
        if (!Set.of("like", "save").contains(kind)) throw invalid();
        lockPost(postId);
        lockComment(postId, commentId);
        String where = " FROM profile_comment_reaction WHERE comment_id=? AND kind=? AND user_id=?";
        Object[] args = {commentId.toString(), kind, user.userId()};
        if (!enabled) db.update("DELETE" + where, args);
        else if (db.queryForList("SELECT 1" + where + " FOR UPDATE", Integer.class, args).isEmpty())
            db.update("INSERT INTO profile_comment_reaction(comment_id,kind,user_id,created_at) VALUES (?,?,?,?)",
                commentId.toString(), kind, user.userId(), System.currentTimeMillis());
    }

    void deleteByAuthor(String userId) {
        db.update("DELETE FROM profile_forum_seen WHERE user_id=?", userId);
        db.update("DELETE FROM profile_forum_report WHERE reporter=?", userId);
        db.update("DELETE FROM profile_comment_reaction WHERE user_id=?", userId);
        db.update("DELETE FROM profile_forum_reaction WHERE user_id=?", userId);
        db.update("DELETE FROM profile_forum_post WHERE author_id=?", userId);
        db.update("DELETE FROM profile_forum_comment WHERE author_id=?", userId);
    }
}
