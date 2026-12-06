package ua.kpi.mailclient.domain.search;

import ua.kpi.mailclient.domain.EmailMessage;
import ua.kpi.mailclient.domain.TextUtil;

public record FromExpression(String value) implements SearchExpression {
    public FromExpression {
        value = TextUtil.normalizeForSearch(value);
    }

    @Override
    public boolean matches(EmailMessage message) {
        return message.from() != null
                && (TextUtil.normalizeForSearch(message.from().name()).contains(value)
                || TextUtil.normalizeForSearch(message.from().email()).contains(value));
    }

    @Override
    public void toSql(SqlBuilder sql) {
        sql.append("(").contains("a.name", value).append(" OR ").contains("a.email", value).append(")");
    }
}
