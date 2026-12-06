package ua.kpi.mailclient.storage;

import ua.kpi.mailclient.domain.Attachment;

import java.nio.file.Path;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

public class AttachmentRepository extends JdbcRepository<Attachment> {
    public AttachmentRepository(Database db) {
        super(db);
    }

    @Override
    protected Attachment map(ResultSet rs) throws SQLException {
        return new Attachment(
                rs.getLong("id"),
                rs.getString("file_name"),
                rs.getString("mime_type"),
                rs.getLong("size"),
                rs.getString("part_ref"),
                getPath(rs, "local_path"));
    }

    public List<Attachment> findByMessage(long messageId) {
        return db.read(c -> list(c, "SELECT * FROM attachment WHERE message_id = ? ORDER BY id", messageId));
    }

    public void updateLocalPath(long attachmentId, Path path) {
        db.inTransaction(c -> update(c, "UPDATE attachment SET local_path = ? WHERE id = ?", path, attachmentId));
    }
}
