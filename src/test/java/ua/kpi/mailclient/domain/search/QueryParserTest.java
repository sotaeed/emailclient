package ua.kpi.mailclient.domain.search;

import org.junit.jupiter.api.Test;
import ua.kpi.mailclient.domain.Address;
import ua.kpi.mailclient.domain.Attachment;
import ua.kpi.mailclient.domain.Category;
import ua.kpi.mailclient.domain.EmailMessage;
import ua.kpi.mailclient.domain.Importance;
import ua.kpi.mailclient.domain.MessageBuilder;
import ua.kpi.mailclient.domain.MessageState;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QueryParserTest {
    private static final EmailMessage REPORT = new MessageBuilder()
            .from(new Address("ivan.petrenko@ukr.net", "Іван Петренко"))
            .subject("Звіт за грудень")
            .attachment(new Attachment(null, "звіт.pdf", "application/pdf", 10, "1", (Path) null))
            .importance(Importance.HIGH)
            .read(false)
            .categories(List.of(new Category(1L, 1, "Робота", "#1a73e8")))
            .state(MessageState.RECEIVED)
            .restore();

    private static final EmailMessage NEWS = new MessageBuilder()
            .from(new Address("news@shop.ua", "Магазин"))
            .subject("Знижки тижня 50%")
            .read(true)
            .state(MessageState.RECEIVED)
            .restore();

    private static boolean matches(String query, EmailMessage m) {
        return QueryParser.parse(query).matches(m);
    }

    @Test
    void termsAreRecognised() {
        assertEquals(new FromExpression("ivan"), QueryParser.parse("from:Ivan"));
        assertEquals(new SubjectExpression("звіт за грудень"), QueryParser.parse("subject:\"Звіт  за грудень\""));
        assertEquals(new FlagExpression(FlagExpression.Flag.ATTACHMENT), QueryParser.parse("has:attachment"));
        assertEquals(new FlagExpression(FlagExpression.Flag.UNREAD), QueryParser.parse("IS:UNREAD"));
        assertEquals(new FlagExpression(FlagExpression.Flag.IMPORTANT), QueryParser.parse("is:important"));
        assertEquals(new CategoryExpression("робота"), QueryParser.parse("category:Робота"));
        assertEquals(new TextExpression("звіт"), QueryParser.parse("Звіт"));
        assertEquals(new TextExpression("за грудень"), QueryParser.parse("\"за грудень\""));
        assertEquals(new TextExpression("re:привіт"), QueryParser.parse("Re:Привіт"), "невідомий ключ – звичайний текст");
    }

    @Test
    void precedenceIsNotThenAndThenOr() {
        // a b OR c  =  (a AND b) OR c
        assertEquals(new OrExpression(new AndExpression(new TextExpression("a"), new TextExpression("b")),
                new TextExpression("c")), QueryParser.parse("a b OR c"));
        // a (b OR c)
        assertEquals(new AndExpression(new TextExpression("a"), new OrExpression(new TextExpression("b"),
                new TextExpression("c"))), QueryParser.parse("a (b OR c)"));
        // -a b  =  (NOT a) AND b
        assertEquals(new AndExpression(new NotExpression(new TextExpression("a")), new TextExpression("b")),
                QueryParser.parse("-a b"));
        // "or" малими літерами – звичайне слово
        assertEquals(new AndExpression(new AndExpression(new TextExpression("a"), new TextExpression("or")),
                new TextExpression("b")), QueryParser.parse("a or b"));
    }

    @Test
    void exampleFromUserGuide() {
        assertTrue(matches("from:ivan has:attachment is:unread", REPORT));
        assertFalse(matches("from:ivan has:attachment is:unread", NEWS));
    }

    @Test
    void cyrillicIsCaseInsensitive() {
        assertTrue(matches("ЗВІТ", REPORT));
        assertTrue(matches("from:петренко", REPORT));
        assertTrue(matches("subject:грудень", REPORT));
        assertTrue(matches("category:РОБОТА", REPORT));
        assertFalse(matches("subject:петренко", REPORT), "ім'я відправника не є темою");
    }

    @Test
    void combinationsWork() {
        assertTrue(matches("знижки OR звіт", NEWS));
        assertTrue(matches("знижки OR звіт", REPORT));
        assertTrue(matches("-is:unread", NEWS));
        assertFalse(matches("-is:unread", REPORT));
        assertTrue(matches("(from:shop OR from:ivan) -has:attachment", NEWS));
        assertFalse(matches("(from:shop OR from:ivan) -has:attachment", REPORT));
        assertTrue(matches("50%", NEWS));
        assertTrue(matches("is:important", REPORT));
        assertFalse(matches("is:important", NEWS));
    }

    @Test
    void syntaxErrorsAreExplained() {
        assertThrows(QuerySyntaxException.class, () -> QueryParser.parse("   "));
        assertThrows(QuerySyntaxException.class, () -> QueryParser.parse("(звіт"));
        assertThrows(QuerySyntaxException.class, () -> QueryParser.parse("звіт)"));
        assertThrows(QuerySyntaxException.class, () -> QueryParser.parse("OR звіт"));
        assertThrows(QuerySyntaxException.class, () -> QueryParser.parse("звіт OR"));
        assertThrows(QuerySyntaxException.class, () -> QueryParser.parse("from:"));
        assertThrows(QuerySyntaxException.class, () -> QueryParser.parse("has:photo"));
        assertThrows(QuerySyntaxException.class, () -> QueryParser.parse("is:starred"));
        assertThrows(QuerySyntaxException.class, () -> QueryParser.parse("\"незакрита фраза"));
        assertThrows(QuerySyntaxException.class, () -> QueryParser.parse("()"));
        QuerySyntaxException e = assertThrows(QuerySyntaxException.class, () -> QueryParser.parse("has:photo"));
        assertTrue(e.getMessage().contains("has:attachment"));
    }

    @Test
    void categoryWithSpaceIsWrittenInQuotes() {
        assertEquals(new CategoryExpression("мої справи"), QueryParser.parse("category:\"Мої справи\""));
        EmailMessage m = REPORT.toBuilder().categories(List.of(new Category(2L, 1, "Мої справи", "#000000"))).restore();
        assertTrue(QueryParser.parse("category:\"мої  справи\"").matches(m));
        assertFalse(QueryParser.parse("category:Мої").matches(m), "без лапок шукається лише перше слово");
    }
}
