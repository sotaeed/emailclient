package ua.kpi.mailclient.domain.search;

import ua.kpi.mailclient.domain.EmailMessage;
import ua.kpi.mailclient.domain.Importance;

public record FlagExpression(Flag flag) implements SearchExpression {
    public enum Flag {
        ATTACHMENT,
        UNREAD,
        IMPORTANT
    }

    @Override
    public boolean matches(EmailMessage message) {
        return switch (flag) {
            case ATTACHMENT -> message.hasAttachments();
            case UNREAD -> !message.isRead();
            case IMPORTANT -> message.importance() == Importance.HIGH;
        };
    }

    @Override
    public void toSql(SqlBuilder sql) {
        switch (flag) {
            case ATTACHMENT -> sql.append("EXISTS (SELECT 1 FROM attachment t WHERE t.message_id = m.id)");
            case UNREAD -> sql.append("m.is_read = 0");
            case IMPORTANT -> sql.append("m.importance = ").param(Importance.HIGH.code());
        }
    }
}
