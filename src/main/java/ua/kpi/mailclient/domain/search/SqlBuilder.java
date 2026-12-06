package ua.kpi.mailclient.domain.search;

import java.util.ArrayList;
import java.util.List;

public final class SqlBuilder {
    public static final String NORMALIZE = "norm";

    private final StringBuilder sql = new StringBuilder();
    private final List<Object> params = new ArrayList<>();

    public SqlBuilder append(String fragment) {
        sql.append(fragment);
        return this;
    }

    public SqlBuilder param(Object value) {
        sql.append('?');
        params.add(value);
        return this;
    }

    public SqlBuilder contains(String column, String normalizedValue) {
        sql.append(NORMALIZE).append('(').append(column).append(") LIKE ");
        param(likeContains(normalizedValue));
        sql.append(" ESCAPE '\\'");
        return this;
    }

    public String sql() {
        return sql.toString();
    }

    public List<Object> params() {
        return List.copyOf(params);
    }

    static String likeContains(String value) {
        return "%" + value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
    }
}
