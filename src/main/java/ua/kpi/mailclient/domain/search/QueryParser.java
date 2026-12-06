package ua.kpi.mailclient.domain.search;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Розбір пошукового запиту рекурсивним спуском. */
public final class QueryParser {
    private enum Kind { TERM, PHRASE, OR, NOT, LPAREN, RPAREN }

    private record Token(Kind kind, String text) {
    }

    private final List<Token> tokens;
    private int position;

    private QueryParser(List<Token> tokens) {
        this.tokens = tokens;
    }

    public static SearchExpression parse(String query) {
        List<Token> tokens = tokenize(query == null ? "" : query);
        if (tokens.isEmpty()) {
            throw new QuerySyntaxException("Запит порожній");
        }
        QueryParser parser = new QueryParser(tokens);
        SearchExpression result = parser.orExpression();
        if (parser.position < tokens.size()) {
            Token extra = tokens.get(parser.position);
            throw new QuerySyntaxException(extra.kind() == Kind.RPAREN
                    ? "Зайва закривна дужка «)»" : "Неочікуване «" + extra.text() + "»");
        }
        return result;
    }

    private SearchExpression orExpression() {
        SearchExpression left = andExpression();
        while (peek(Kind.OR)) {
            position++;
            if (atEnd() || peek(Kind.RPAREN) || peek(Kind.OR)) {
                throw new QuerySyntaxException("Після OR має бути умова");
            }
            left = new OrExpression(left, andExpression());
        }
        return left;
    }

    private SearchExpression andExpression() {
        SearchExpression left = unary();
        while (!atEnd() && !peek(Kind.OR) && !peek(Kind.RPAREN)) {
            left = new AndExpression(left, unary());
        }
        return left;
    }

    private SearchExpression unary() {
        if (peek(Kind.NOT)) {
            position++;
            if (atEnd() || peek(Kind.RPAREN) || peek(Kind.OR)) {
                throw new QuerySyntaxException("Після знака «-» має бути умова");
            }
            return new NotExpression(unary());
        }
        return primary();
    }

    private SearchExpression primary() {
        if (atEnd()) {
            throw new QuerySyntaxException("Запит обірвано: очікується умова");
        }
        Token t = tokens.get(position++);
        return switch (t.kind()) {
            case LPAREN -> {
                if (peek(Kind.RPAREN)) {
                    throw new QuerySyntaxException("Порожні дужки «()»");
                }
                SearchExpression inner = orExpression();
                if (!peek(Kind.RPAREN)) {
                    throw new QuerySyntaxException("Бракує закривної дужки «)»");
                }
                position++;
                yield inner;
            }
            case PHRASE -> new TextExpression(t.text());
            case TERM -> term(t.text());
            case OR -> throw new QuerySyntaxException("Запит не може починатися з OR");
            case RPAREN -> throw new QuerySyntaxException("Зайва закривна дужка «)»");
            case NOT -> throw new IllegalStateException("unreachable");
        };
    }

    private static SearchExpression term(String text) {
        int colon = text.indexOf(':');
        if (colon > 0) {
            String key = text.substring(0, colon).toLowerCase(Locale.ROOT);
            String value = text.substring(colon + 1);
            switch (key) {
                case "from":
                    return new FromExpression(required(key, value));
                case "subject":
                    return new SubjectExpression(required(key, value));
                case "category":
                    return new CategoryExpression(required(key, value));
                case "has":
                    if (required(key, value).equalsIgnoreCase("attachment")) {
                        return new FlagExpression(FlagExpression.Flag.ATTACHMENT);
                    }
                    throw new QuerySyntaxException("Невідома умова «has:" + value + "». Доступна: has:attachment");
                case "is":
                    String flag = required(key, value).toLowerCase(Locale.ROOT);
                    if (flag.equals("unread")) {
                        return new FlagExpression(FlagExpression.Flag.UNREAD);
                    }
                    if (flag.equals("important")) {
                        return new FlagExpression(FlagExpression.Flag.IMPORTANT);
                    }
                    throw new QuerySyntaxException("Невідома умова «is:" + value + "». Доступні: is:unread, is:important");
                default:
                    break;  // напр. «Re:» – звичайний текст
            }
        }
        return new TextExpression(text);
    }

    private static String required(String key, String value) {
        if (value.isBlank()) {
            throw new QuerySyntaxException("Після «" + key + ":» має бути значення");
        }
        return value;
    }

    private boolean peek(Kind kind) {
        return position < tokens.size() && tokens.get(position).kind() == kind;
    }

    private boolean atEnd() {
        return position >= tokens.size();
    }

    private static List<Token> tokenize(String query) {
        List<Token> result = new ArrayList<>();
        int i = 0;
        int n = query.length();
        while (i < n) {
            char c = query.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
            } else if (c == '(') {
                result.add(new Token(Kind.LPAREN, "("));
                i++;
            } else if (c == ')') {
                result.add(new Token(Kind.RPAREN, ")"));
                i++;
            } else if (c == '-' && i + 1 < n && !Character.isWhitespace(query.charAt(i + 1))) {
                result.add(new Token(Kind.NOT, "-"));
                i++;
            } else if (c == '"') {
                int end = closingQuote(query, i);
                result.add(new Token(Kind.PHRASE, query.substring(i + 1, end)));
                i = end + 1;
            } else {
                StringBuilder word = new StringBuilder();
                while (i < n && !Character.isWhitespace(query.charAt(i)) && query.charAt(i) != '(' && query.charAt(i) != ')') {
                    if (query.charAt(i) == '"') {
                        // Значення в лапках після ключа: subject:"звіт за грудень"
                        int end = closingQuote(query, i);
                        word.append(query, i + 1, end);
                        i = end + 1;
                    } else {
                        word.append(query.charAt(i++));
                    }
                }
                String text = word.toString();
                result.add(text.equals("OR") ? new Token(Kind.OR, text) : new Token(Kind.TERM, text));
            }
        }
        return result;
    }

    private static int closingQuote(String query, int open) {
        int end = query.indexOf('"', open + 1);
        if (end < 0) {
            throw new QuerySyntaxException("Бракує закривних лапок");
        }
        return end;
    }
}
