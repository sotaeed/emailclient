package ua.kpi.mailclient.domain.search;

import ua.kpi.mailclient.domain.EmailMessage;

/** Вираз пошукового запиту (Interpreter). */
public interface SearchExpression {
    boolean matches(EmailMessage message);

    void toSql(SqlBuilder sql);
}
