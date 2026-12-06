package ua.kpi.mailclient.storage;

import ua.kpi.mailclient.domain.OperationType;
import ua.kpi.mailclient.domain.PendingOperation;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

public class PendingOperationRepository extends JdbcRepository<PendingOperation> {
    public PendingOperationRepository(Database db) {
        super(db);
    }

    @Override
    protected PendingOperation map(ResultSet rs) throws SQLException {
        return new PendingOperation(
                rs.getLong("id"),
                rs.getLong("message_id"),
                OperationType.valueOf(rs.getString("op_type")),
                rs.getString("payload"),
                getInstant(rs, "created_at"),
                rs.getInt("attempts"));
    }

    public PendingOperation enqueue(PendingOperation op) {
        return db.inTransaction(c -> op.withId(insertReturningId(c,
                "INSERT INTO pending_operation (message_id, op_type, payload, created_at, attempts) "
                        + "VALUES (?, ?, ?, ?, ?) RETURNING id",
                op.messageId(), op.type(), op.payload(), op.createdAt(), op.attempts()).orElseThrow()));
    }

    public List<PendingOperation> findByAccount(long accountId) {
        return db.read(c -> list(c, "SELECT p.* FROM pending_operation p JOIN message m ON m.id = p.message_id "
                + "JOIN folder f ON f.id = m.folder_id WHERE f.account_id = ? ORDER BY p.created_at, p.id", accountId));
    }

    public void remove(long id) {
        db.inTransaction(c -> update(c, "DELETE FROM pending_operation WHERE id = ?", id));
    }

    public void incrementAttempts(long id) {
        db.inTransaction(c -> update(c, "UPDATE pending_operation SET attempts = attempts + 1 WHERE id = ?", id));
    }
}
