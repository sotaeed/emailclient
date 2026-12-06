package ua.kpi.mailclient.domain.search;

import ua.kpi.mailclient.domain.EmailMessage;
import ua.kpi.mailclient.domain.TextUtil;

public record SubjectExpression(String value) implements SearchExpression {
    public SubjectExpression {
        value = TextUtil.normalizeForSearch(value);
    }

    @Override
    public boolean matches(EmailMessage message) {
        return TextUtil.normalizeForSearch(message.subject()).contains(value);
    }

    @Override
    public void toSql(SqlBuilder sql) {
        sql.contains("m.subject", value);
    }
}
