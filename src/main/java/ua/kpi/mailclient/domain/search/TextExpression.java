package ua.kpi.mailclient.domain.search;

import ua.kpi.mailclient.domain.EmailMessage;
import ua.kpi.mailclient.domain.TextUtil;

public record TextExpression(String value) implements SearchExpression {
    public TextExpression {
        value = TextUtil.normalizeForSearch(value);
    }

    @Override
    public boolean matches(EmailMessage message) {
        return message.searchText().contains(value);
    }

    @Override
    public void toSql(SqlBuilder sql) {
        sql.append("m.search_text LIKE ").param(SqlBuilder.likeContains(value)).append(" ESCAPE '\\'");
    }
}
