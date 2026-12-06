package ua.kpi.mailclient.domain.search;

import ua.kpi.mailclient.domain.EmailMessage;
import ua.kpi.mailclient.domain.TextUtil;

public record CategoryExpression(String name) implements SearchExpression {
    public CategoryExpression {
        name = TextUtil.normalizeForSearch(name);
    }

    @Override
    public boolean matches(EmailMessage message) {
        return message.categories().stream().anyMatch(k -> TextUtil.normalizeForSearch(k.name()).equals(name));
    }

    @Override
    public void toSql(SqlBuilder sql) {
        sql.append("EXISTS (SELECT 1 FROM message_category mc JOIN category k ON k.id = mc.category_id "
                + "WHERE mc.message_id = m.id AND " + SqlBuilder.NORMALIZE + "(k.name) = ").param(name).append(")");
    }
}
