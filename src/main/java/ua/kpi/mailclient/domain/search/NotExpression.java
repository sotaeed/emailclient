package ua.kpi.mailclient.domain.search;

import ua.kpi.mailclient.domain.EmailMessage;

public record NotExpression(SearchExpression operand) implements SearchExpression {
    @Override
    public boolean matches(EmailMessage message) {
        return !operand.matches(message);
    }

    @Override
    public void toSql(SqlBuilder sql) {
        sql.append("NOT (");
        operand.toSql(sql);
        sql.append(")");
    }
}
