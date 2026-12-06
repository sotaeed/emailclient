package ua.kpi.mailclient.storage;

import ua.kpi.mailclient.domain.Folder;
import ua.kpi.mailclient.domain.FolderType;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

public class FolderRepository extends JdbcRepository<Folder> {
    private static final String ORDER = " ORDER BY CASE type WHEN 'INBOX' THEN 0 WHEN 'DRAFTS' THEN 1 "
            + "WHEN 'SENT' THEN 2 WHEN 'TRASH' THEN 3 ELSE 4 END, display_name COLLATE NOCASE";

    public FolderRepository(Database db) {
        super(db);
    }

    @Override
    protected Folder map(ResultSet rs) throws SQLException {
        return new Folder(
                rs.getLong("id"),
                rs.getLong("account_id"),
                rs.getString("server_name"),
                rs.getString("display_name"),
                FolderType.valueOf(rs.getString("type")),
                getLong(rs, "uid_validity"));
    }

    public List<Folder> findByAccount(long accountId) {
        return db.read(c -> list(c, "SELECT * FROM folder WHERE account_id = ?" + ORDER, accountId));
    }

    public Optional<Folder> findById(long id) {
        return db.read(c -> one(c, "SELECT * FROM folder WHERE id = ?", id));
    }

    public Optional<Folder> findByType(long accountId, FolderType type) {
        return db.read(c -> one(c, "SELECT * FROM folder WHERE account_id = ? AND type = ? "
                        + "ORDER BY CASE WHEN server_name LIKE ? THEN 1 ELSE 0 END, id LIMIT 1",
                accountId, type, Folder.LOCAL_PREFIX + "%"));
    }

    public Folder upsert(Folder f) {
        return db.inTransaction(c -> {
            long id = insertReturningId(c,
                    "INSERT INTO folder (account_id, server_name, display_name, type, uid_validity) VALUES (?, ?, ?, ?, ?) "
                            + "ON CONFLICT (account_id, server_name) DO UPDATE SET display_name = excluded.display_name, "
                            + "type = excluded.type RETURNING id",
                    f.accountId(), f.serverName(), f.displayName(), f.type(), f.uidValidity()).orElseThrow();
            return f.withId(id);
        });
    }

    public Folder ensureFolder(long accountId, FolderType type) {
        return findByType(accountId, type).orElseGet(() -> upsert(new Folder(null, accountId,
                Folder.LOCAL_PREFIX + localName(type), defaultDisplayName(type), type, null)));
    }

    private static String localName(FolderType type) {
        return switch (type) {
            case INBOX -> "Inbox";
            case SENT -> "Sent";
            case DRAFTS -> "Drafts";
            case TRASH -> "Trash";
            case CUSTOM -> "Folder";
        };
    }

    private static String defaultDisplayName(FolderType type) {
        return switch (type) {
            case INBOX -> "Вхідні";
            case SENT -> "Надіслані";
            case DRAFTS -> "Чернетки";
            case TRASH -> "Видалені";
            case CUSTOM -> "Папка";
        };
    }

    public void updateUidValidity(long folderId, long uidValidity) {
        db.inTransaction(c -> update(c, "UPDATE folder SET uid_validity = ? WHERE id = ?", uidValidity, folderId));
    }

    public void delete(long id) {
        db.inTransaction(c -> update(c, "DELETE FROM folder WHERE id = ?", id));
    }
}
