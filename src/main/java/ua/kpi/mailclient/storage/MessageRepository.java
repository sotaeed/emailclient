package ua.kpi.mailclient.storage;

import ua.kpi.mailclient.domain.Address;
import ua.kpi.mailclient.domain.Attachment;
import ua.kpi.mailclient.domain.Category;
import ua.kpi.mailclient.domain.EmailMessage;
import ua.kpi.mailclient.domain.Importance;
import ua.kpi.mailclient.domain.MessageBuilder;
import ua.kpi.mailclient.domain.MessageState;
import ua.kpi.mailclient.domain.ParticipantRole;
import ua.kpi.mailclient.domain.SortOrder;
import ua.kpi.mailclient.domain.SyncState;
import ua.kpi.mailclient.domain.search.SearchExpression;
import ua.kpi.mailclient.domain.search.SqlBuilder;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public class MessageRepository extends JdbcRepository<EmailMessage> {
    private static final String JOIN_FROM = "LEFT JOIN participant p ON p.message_id = m.id AND p.role = 'FROM' "
            + "LEFT JOIN address a ON a.id = p.address_id ";
    private static final String SELECT = "SELECT m.*, a.email AS from_email, a.name AS from_name FROM message m " + JOIN_FROM;

    public MessageRepository(Database db) {
        super(db);
    }

    @Override
    protected EmailMessage map(ResultSet rs) throws SQLException {
        MessageBuilder b = new MessageBuilder()
                .id(rs.getLong("id"))
                .folderId(rs.getLong("folder_id"))
                .serverUid(rs.getString("server_uid"))
                .messageIdHeader(rs.getString("message_id"))
                .inReplyTo(rs.getString("in_reply_to"))
                .subject(rs.getString("subject"))
                .textBody(rs.getString("body_text"))
                .htmlBody(rs.getString("body_html"))
                .sentAt(getInstant(rs, "sent_at"))
                .state(MessageState.valueOf(rs.getString("state")))
                .importance(Importance.fromCode(rs.getInt("importance")))
                .read(rs.getInt("is_read") == 1)
                .bodyLoaded(rs.getInt("body_loaded") == 1)
                .syncState(SyncState.valueOf(rs.getString("sync_state")));
        String fromEmail = rs.getString("from_email");
        if (fromEmail != null) {
            b.from(new Address(fromEmail, rs.getString("from_name")));
        }
        return b.restore();
    }

    public List<EmailMessage> findByFolder(long folderId, SortOrder order) {
        return db.read(c -> listWithDetails(c, "m.folder_id = ?", List.of(folderId), order));
    }

    public List<EmailMessage> searchInFolder(long folderId, SearchExpression expression, SortOrder order) {
        return search("m.folder_id = ?", folderId, expression, order);
    }

    public List<EmailMessage> searchInAccount(long accountId, SearchExpression expression, SortOrder order) {
        return search("m.folder_id IN (SELECT id FROM folder WHERE account_id = ?)", accountId, expression, order);
    }

    private List<EmailMessage> search(String scope, long scopeId, SearchExpression expression, SortOrder order) {
        SqlBuilder sql = new SqlBuilder().append(scope).append(" AND ");
        List<Object> params = new ArrayList<>();
        params.add(scopeId);
        expression.toSql(sql);
        params.addAll(sql.params());
        return db.read(c -> listWithDetails(c, sql.sql(), params, order));
    }

    private List<EmailMessage> listWithDetails(Connection c, String where, List<Object> params, SortOrder order)
            throws SQLException {
        String sortSql = order == SortOrder.DATE_ASC ? " ORDER BY m.sent_at ASC, m.id ASC" : " ORDER BY m.sent_at DESC, m.id DESC";
        Object[] args = params.toArray();
        List<EmailMessage> messages = list(c, SELECT + "WHERE " + where + sortSql, args);
        String ids = "SELECT m.id FROM message m " + JOIN_FROM + "WHERE " + where;
        Map<Long, List<Attachment>> attachments = attachmentsByMessage(c,
                "SELECT * FROM attachment WHERE message_id IN (" + ids + ") ORDER BY id", args);
        Map<Long, List<Category>> categories = categoriesByMessage(c,
                "SELECT mc.message_id, k.* FROM message_category mc JOIN category k ON k.id = mc.category_id "
                        + "WHERE mc.message_id IN (" + ids + ") ORDER BY k.name", args);
        List<EmailMessage> result = new ArrayList<>(messages.size());
        for (EmailMessage m : messages) {
            result.add(m.toBuilder()
                    .attachments(attachments.getOrDefault(m.id(), List.of()))
                    .categories(categories.getOrDefault(m.id(), List.of()))
                    .restore());
        }
        return result;
    }

    public Optional<EmailMessage> findById(long id) {
        return db.read(c -> {
            Optional<EmailMessage> found = one(c, SELECT + "WHERE m.id = ?", id);
            if (found.isEmpty()) {
                return found;
            }
            MessageBuilder b = found.get().toBuilder();
            try (PreparedStatement ps = c.prepareStatement("SELECT p.role, a.email, a.name FROM participant p "
                    + "JOIN address a ON a.id = p.address_id WHERE p.message_id = ? AND p.role <> 'FROM' ORDER BY a.id")) {
                bind(ps, id);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        Address a = new Address(rs.getString("email"), rs.getString("name"));
                        switch (ParticipantRole.valueOf(rs.getString("role"))) {
                            case TO -> b.to(a);
                            case CC -> b.cc(a);
                            case BCC -> b.bcc(a);
                            default -> { }
                        }
                    }
                }
            }
            b.attachments(attachmentsByMessage(c, "SELECT * FROM attachment WHERE message_id = ? ORDER BY id", id)
                    .getOrDefault(id, List.of()));
            b.categories(categoriesByMessage(c, "SELECT mc.message_id, k.* FROM message_category mc "
                    + "JOIN category k ON k.id = mc.category_id WHERE mc.message_id = ? ORDER BY k.name", id)
                    .getOrDefault(id, List.of()));
            return Optional.of(b.restore());
        });
    }

    public Set<String> findServerUids(long folderId) {
        return db.read(c -> {
            Set<String> uids = new HashSet<>();
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT server_uid FROM message WHERE folder_id = ? AND server_uid IS NOT NULL")) {
                bind(ps, folderId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        uids.add(rs.getString(1));
                    }
                }
            }
            return uids;
        });
    }

    public int countUnread(long folderId) {
        return db.read(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM message WHERE folder_id = ? AND is_read = 0")) {
                bind(ps, folderId);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? rs.getInt(1) : 0;
                }
            }
        });
    }

    public Optional<Long> insertIfAbsent(Connection c, EmailMessage m) throws SQLException {
        if (m.serverUid() != null && m.messageIdHeader() != null) {
            // локальна копія вже є (надісланий або переміщений лист) – прив'язуємо її до UID
            int adopted = update(c, "UPDATE message SET server_uid = ? WHERE folder_id = ? AND server_uid IS NULL "
                    + "AND message_id = ? AND state IN ('SENT', 'RECEIVED')", m.serverUid(), m.folderId(), m.messageIdHeader());
            if (adopted > 0) {
                return Optional.empty();
            }
        }
        Optional<Long> id = insertReturningId(c,
                "INSERT INTO message (folder_id, server_uid, message_id, in_reply_to, subject, body_text, body_html, "
                        + "search_text, sent_at, state, importance, is_read, body_loaded, sync_state) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) "
                        + "ON CONFLICT (folder_id, server_uid) DO NOTHING RETURNING id",
                messageParams(m));
        if (id.isPresent()) {
            insertDetails(c, id.get(), m);
        }
        return id;
    }

    public boolean insertIfAbsent(EmailMessage m) {
        return db.inTransaction(c -> insertIfAbsent(c, m).isPresent());
    }

    public int insertAllIfAbsent(List<EmailMessage> list) {
        if (list.isEmpty()) {
            return 0;
        }
        return db.inTransaction(c -> {
            int added = 0;
            for (EmailMessage m : list) {
                if (insertIfAbsent(c, m).isPresent()) {
                    added++;
                }
            }
            return added;
        });
    }

    public int deleteByServerUids(long folderId, Collection<String> serverUids) {
        if (serverUids.isEmpty()) {
            return 0;
        }
        return db.inTransaction(c -> {
            int removed = 0;
            try (PreparedStatement ps = c.prepareStatement(
                    "DELETE FROM message WHERE folder_id = ? AND server_uid = ? AND sync_state = 'SYNCED'")) {
                for (String uid : serverUids) {
                    bind(ps, folderId, uid);
                    removed += ps.executeUpdate();
                }
            }
            return removed;
        });
    }

    public int deleteServerCopies(long folderId) {
        return db.inTransaction(c -> update(c, "DELETE FROM message WHERE folder_id = ? AND server_uid IS NOT NULL", folderId));
    }

    public void refreshSyncState(long messageId) {
        db.inTransaction(c -> update(c, "UPDATE message SET sync_state = CASE WHEN EXISTS "
                + "(SELECT 1 FROM pending_operation p WHERE p.message_id = message.id) THEN 'PENDING' ELSE 'SYNCED' END "
                + "WHERE id = ?", messageId));
    }

    public EmailMessage saveLocal(EmailMessage m) {
        return db.inTransaction(c -> {
            if (m.id() == null) {
                long id = insertReturningId(c,
                        "INSERT INTO message (folder_id, server_uid, message_id, in_reply_to, subject, body_text, body_html, "
                                + "search_text, sent_at, state, importance, is_read, body_loaded, sync_state) "
                                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id",
                        messageParams(m)).orElseThrow();
                insertDetails(c, id, m);
                return m.withId(id);
            }
            Object[] p = messageParams(m);
            Object[] params = new Object[p.length + 1];
            System.arraycopy(p, 0, params, 0, p.length);
            params[p.length] = m.id();
            update(c, "UPDATE message SET folder_id = ?, server_uid = ?, message_id = ?, in_reply_to = ?, subject = ?, "
                    + "body_text = ?, body_html = ?, search_text = ?, sent_at = ?, state = ?, importance = ?, "
                    + "is_read = ?, body_loaded = ?, sync_state = ? WHERE id = ?", params);
            update(c, "DELETE FROM participant WHERE message_id = ?", m.id());
            update(c, "DELETE FROM attachment WHERE message_id = ?", m.id());
            update(c, "DELETE FROM message_category WHERE message_id = ?", m.id());
            insertDetails(c, m.id(), m);
            return m;
        });
    }

    public void updateFlags(EmailMessage m) {
        db.inTransaction(c -> update(c, "UPDATE message SET is_read = ?, importance = ?, sync_state = ? WHERE id = ?",
                m.isRead(), m.importance(), m.syncState(), m.id()));
    }

    public void setBody(long id, String text, String html) {
        db.inTransaction(c -> update(c, "UPDATE message SET body_text = ?, body_html = ?, body_loaded = 1 WHERE id = ?",
                text, html, id));
    }

    public Set<String> findServerUidsByAccount(long accountId) {
        return db.read(c -> {
            Set<String> uids = new HashSet<>();
            try (PreparedStatement ps = c.prepareStatement("SELECT m.server_uid FROM message m JOIN folder f ON f.id = m.folder_id "
                    + "WHERE f.account_id = ? AND m.server_uid IS NOT NULL")) {
                bind(ps, accountId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        uids.add(rs.getString(1));
                    }
                }
            }
            return uids;
        });
    }

    public void relocate(long id, long folderId, String serverUid, SyncState syncState) {
        db.inTransaction(c -> update(c, "UPDATE message SET folder_id = ?, server_uid = ?, sync_state = ? WHERE id = ?",
                folderId, serverUid, syncState, id));
    }

    public boolean assignServerUid(long id, String serverUid) {
        return db.inTransaction(c -> update(c, "UPDATE message SET server_uid = ? WHERE id = ? AND NOT EXISTS "
                + "(SELECT 1 FROM message x WHERE x.folder_id = (SELECT folder_id FROM message WHERE id = ?) "
                + "AND x.server_uid = ? AND x.id <> ?)", serverUid, id, id, serverUid, id) > 0);
    }

    public void deleteAll(Collection<Long> ids) {
        if (ids.isEmpty()) {
            return;
        }
        db.inTransaction(c -> {
            try (PreparedStatement ps = c.prepareStatement("DELETE FROM message WHERE id = ?")) {
                for (Long id : ids) {
                    bind(ps, id);
                    ps.executeUpdate();
                }
            }
            return null;
        });
    }

    public void moveToFolder(long id, long folderId) {
        db.inTransaction(c -> update(c, "UPDATE message SET folder_id = ? WHERE id = ?", folderId, id));
    }

    public void delete(long id) {
        db.inTransaction(c -> update(c, "DELETE FROM message WHERE id = ?", id));
    }

    private static Object[] messageParams(EmailMessage m) {
        return new Object[]{
                m.folderId(), m.serverUid(), m.messageIdHeader(), m.inReplyTo(), m.subject(), m.textBody(), m.htmlBody(),
                m.searchText(), m.sentAt(), m.state(), m.importance(), m.isRead(), m.isBodyLoaded(), m.syncState()
        };
    }

    private static void insertDetails(Connection c, long messageId, EmailMessage m) throws SQLException {
        if (m.from() != null) {
            insertParticipant(c, messageId, m.from(), ParticipantRole.FROM);
        }
        for (Address a : m.to()) {
            insertParticipant(c, messageId, a, ParticipantRole.TO);
        }
        for (Address a : m.cc()) {
            insertParticipant(c, messageId, a, ParticipantRole.CC);
        }
        for (Address a : m.bcc()) {
            insertParticipant(c, messageId, a, ParticipantRole.BCC);
        }
        for (Attachment a : m.attachments()) {
            update(c, "INSERT INTO attachment (message_id, file_name, mime_type, size, part_ref, local_path) "
                    + "VALUES (?, ?, ?, ?, ?, ?)", messageId, a.fileName(), a.mimeType(), a.size(), a.partRef(), a.localPath());
        }
        for (Category k : m.categories()) {
            update(c, "INSERT INTO message_category (message_id, category_id) VALUES (?, ?) ON CONFLICT DO NOTHING",
                    messageId, k.id());
        }
    }

    private static void insertParticipant(Connection c, long messageId, Address a, ParticipantRole role) throws SQLException {
        long addressId = insertReturningId(c,
                "INSERT INTO address (email, name) VALUES (?, ?) ON CONFLICT (email) DO UPDATE SET "
                        + "name = CASE WHEN excluded.name <> '' THEN excluded.name ELSE address.name END RETURNING id",
                a.email(), a.name()).orElseThrow();
        update(c, "INSERT INTO participant (message_id, address_id, role) VALUES (?, ?, ?) ON CONFLICT DO NOTHING",
                messageId, addressId, role);
    }

    private static Map<Long, List<Attachment>> attachmentsByMessage(Connection c, String sql, Object... params) throws SQLException {
        Map<Long, List<Attachment>> result = new HashMap<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            bind(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.computeIfAbsent(rs.getLong("message_id"), k -> new ArrayList<>()).add(new Attachment(
                            rs.getLong("id"), rs.getString("file_name"), rs.getString("mime_type"), rs.getLong("size"),
                            rs.getString("part_ref"), getPath(rs, "local_path")));
                }
            }
        }
        return result;
    }

    private static Map<Long, List<Category>> categoriesByMessage(Connection c, String sql, Object... params) throws SQLException {
        Map<Long, List<Category>> result = new HashMap<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            bind(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.computeIfAbsent(rs.getLong("message_id"), k -> new ArrayList<>()).add(new Category(
                            rs.getLong("id"), rs.getLong("account_id"), rs.getString("name"), rs.getString("color")));
                }
            }
        }
        return result;
    }
}
