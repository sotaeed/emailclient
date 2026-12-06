package ua.kpi.mailclient.storage;

import ua.kpi.mailclient.domain.Category;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

public class CategoryRepository extends JdbcRepository<Category> {
    public CategoryRepository(Database db) {
        super(db);
    }

    @Override
    protected Category map(ResultSet rs) throws SQLException {
        return new Category(rs.getLong("id"), rs.getLong("account_id"), rs.getString("name"), rs.getString("color"));
    }

    public List<Category> findByAccount(long accountId) {
        return db.read(c -> list(c, "SELECT * FROM category WHERE account_id = ? ORDER BY name COLLATE NOCASE", accountId));
    }

    public List<Category> findByMessage(long messageId) {
        return db.read(c -> list(c, "SELECT k.* FROM category k JOIN message_category mc ON mc.category_id = k.id "
                + "WHERE mc.message_id = ? ORDER BY k.name COLLATE NOCASE", messageId));
    }

    public Category save(Category k) {
        return db.inTransaction(c -> {
            if (k.id() == null) {
                long id = insertReturningId(c, "INSERT INTO category (account_id, name, color) VALUES (?, ?, ?) RETURNING id",
                        k.accountId(), k.name(), k.color()).orElseThrow();
                return k.withId(id);
            }
            update(c, "UPDATE category SET name = ?, color = ? WHERE id = ?", k.name(), k.color(), k.id());
            return k;
        });
    }

    public void delete(long id) {
        db.inTransaction(c -> update(c, "DELETE FROM category WHERE id = ?", id));
    }

    public void assign(long messageId, long categoryId) {
        db.inTransaction(c -> update(c,
                "INSERT INTO message_category (message_id, category_id) VALUES (?, ?) ON CONFLICT DO NOTHING",
                messageId, categoryId));
    }

    public void unassign(long messageId, long categoryId) {
        db.inTransaction(c -> update(c, "DELETE FROM message_category WHERE message_id = ? AND category_id = ?",
                messageId, categoryId));
    }
}
