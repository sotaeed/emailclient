package ua.kpi.mailclient.domain.search;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class SqlBuilderTest {
    private static SqlBuilder sql(String query) {
        SqlBuilder sql = new SqlBuilder();
        QueryParser.parse(query).toSql(sql);
        return sql;
    }

    @Test
    void conditionsAreCombinedWithParameters() {
        SqlBuilder sql = sql("from:Ivan has:attachment -is:unread");
        assertEquals("(((norm(a.name) LIKE ? ESCAPE '\\' OR norm(a.email) LIKE ? ESCAPE '\\') "
                + "AND EXISTS (SELECT 1 FROM attachment t WHERE t.message_id = m.id)) AND NOT (m.is_read = 0))", sql.sql());
        assertEquals(List.of("%ivan%", "%ivan%"), sql.params());
    }

    @Test
    void userInputNeverBecomesSqlText() {
        SqlBuilder sql = sql("subject:\"'; DROP TABLE message; --\" OR 100%_");
        assertFalse(sql.sql().contains("DROP"));
        assertEquals(List.of("%'; drop table message; --%", "%100\\%\\_%"), sql.params());
    }

    @Test
    void categoryAndImportance() {
        SqlBuilder sql = sql("category:Робота OR is:important");
        assertEquals("(EXISTS (SELECT 1 FROM message_category mc JOIN category k ON k.id = mc.category_id "
                + "WHERE mc.message_id = m.id AND norm(k.name) = ?) OR m.importance = ?)", sql.sql());
        assertEquals(List.of("робота", 2), sql.params());
    }
}
