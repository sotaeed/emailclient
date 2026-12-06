package ua.kpi.mailclient.domain.search;

import ua.kpi.mailclient.domain.EmailMessage;

public record OrExpression(SearchExpression left, SearchExpression right) implements SearchExpression {
    @Override
    public boolean matches(EmailMessage message) {
        return left.matches(message) || right.matches(message);
    }

    @Override
    public void toSql(SqlBuilder sql) {
        sql.append("(");
        left.toSql(sql);
        sql.append(" OR ");
        right.toSql(sql);
        sql.append(")");
    }
}
