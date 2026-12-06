package ua.kpi.mailclient.domain.search;

import java.io.Serial;

public class QuerySyntaxException extends RuntimeException {
    @Serial
    private static final long serialVersionUID = 1L;

    public QuerySyntaxException(String message) {
        super(message);
    }
}
