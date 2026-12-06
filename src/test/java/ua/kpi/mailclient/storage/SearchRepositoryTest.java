package ua.kpi.mailclient.storage;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ua.kpi.mailclient.domain.Account;
import ua.kpi.mailclient.domain.Address;
import ua.kpi.mailclient.domain.Attachment;
import ua.kpi.mailclient.domain.Category;
import ua.kpi.mailclient.domain.EmailMessage;
import ua.kpi.mailclient.domain.Folder;
import ua.kpi.mailclient.domain.FolderType;
import ua.kpi.mailclient.domain.Importance;
import ua.kpi.mailclient.domain.MessageBuilder;
import ua.kpi.mailclient.domain.MessageState;
import ua.kpi.mailclient.domain.Protocol;
import ua.kpi.mailclient.domain.ServerSettings;
import ua.kpi.mailclient.domain.SortOrder;
import ua.kpi.mailclient.domain.search.QueryParser;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SearchRepositoryTest {
    private static Database db;
    private final AccountRepository accounts = new AccountRepository(db);
    private final FolderRepository folders = new FolderRepository(db);
    private final MessageRepository messages = new MessageRepository(db);
    private final CategoryRepository categories = new CategoryRepository(db);

    private Account account;
    private Folder inbox;
    private Folder archive;

    @BeforeAll
    static void openDatabase() {
        db = TestDatabase.open();
    }

    @AfterAll
    static void closeDatabase() {
        TestDatabase.close();
    }

    @BeforeEach
    void prepare() {
        TestDatabase.clear();
        account = accounts.save(new Account(null, null, "me@gmail.com", "",
                new ServerSettings(Protocol.IMAP, "imap.gmail.com", 993),
                new ServerSettings(Protocol.SMTP, "smtp.gmail.com", 465), "EmailClient:me@gmail.com"));
        inbox = folders.upsert(new Folder(null, account.id(), "INBOX", "Вхідні", FolderType.INBOX, null));
        archive = folders.upsert(new Folder(null, account.id(), "Archive", "Архів", FolderType.CUSTOM, null));

        add(inbox, "1", new Address("ivan@ukr.net", "Іван Петренко"), "Звіт за грудень", false, Importance.HIGH, true);
        add(inbox, "2", new Address("news@shop.ua", "Магазин"), "Знижки 50% цього тижня", true, Importance.NORMAL, false);
        add(archive, "3", new Address("olena@gmail.com", "Олена"), "ЗВІТ за листопад", true, Importance.LOW, false);

        Category work = categories.save(new Category(null, account.id(), "Робота", "#1a73e8"));
        EmailMessage report = find(inbox, "1");
        categories.assign(report.id(), work.id());
    }

    private void add(Folder folder, String uid, Address from, String subject, boolean read, Importance importance,
                     boolean withAttachment) {
        MessageBuilder b = new MessageBuilder().folderId(folder.id()).serverUid(uid).from(from).subject(subject)
                .read(read).importance(importance).sentAt(Instant.ofEpochSecond(1_700_000_000L + Long.parseLong(uid)))
                .state(MessageState.RECEIVED);
        if (withAttachment) {
            b.attachment(new Attachment(null, "звіт.pdf", "application/pdf", 100, "1", (Path) null));
        }
        messages.insertIfAbsent(b.restore());
    }

    private EmailMessage find(Folder folder, String uid) {
        return messages.findByFolder(folder.id(), SortOrder.DATE_DESC).stream()
                .filter(m -> uid.equals(m.serverUid())).findFirst().orElseThrow();
    }

    private List<String> inInbox(String query) {
        return messages.searchInFolder(inbox.id(), QueryParser.parse(query), SortOrder.DATE_DESC)
                .stream().map(EmailMessage::serverUid).toList();
    }

    private List<String> inAccount(String query) {
        return messages.searchInAccount(account.id(), QueryParser.parse(query), SortOrder.DATE_DESC)
                .stream().map(EmailMessage::serverUid).toList();
    }

    @Test
    void cyrillicSearchIgnoresCase() {
        assertEquals(List.of("1"), inInbox("звіт"));
        assertEquals(List.of("1"), inInbox("subject:ГРУДЕНЬ"));
        assertEquals(List.of("1"), inInbox("from:петренко"));
        assertEquals(List.of("3", "1"), inAccount("звіт"));
    }

    @Test
    void flagsAndCategories() {
        assertEquals(List.of("1"), inInbox("from:ivan has:attachment is:unread"));
        assertEquals(List.of("1"), inInbox("is:important"));
        assertEquals(List.of("1"), inInbox("category:робота"));
        assertEquals(List.of("2"), inInbox("-has:attachment"));
    }

    @Test
    void orNotAndGrouping() {
        assertEquals(List.of("2", "1"), inInbox("знижки OR звіт"));
        assertEquals(List.of("3"), inAccount("звіт -is:unread"));
        assertEquals(List.of("3", "2"), inAccount("(from:shop OR from:olena) -category:Робота"));
    }

    @Test
    void likeWildcardsInQueryAreLiteral() {
        assertEquals(List.of("2"), inInbox("50%"));
        assertTrue(inInbox("5_%").isEmpty());
    }

    @Test
    void searchResultsCarryAttachmentsAndCategories() {
        EmailMessage found = messages.searchInFolder(inbox.id(), QueryParser.parse("звіт"), SortOrder.DATE_DESC).get(0);
        assertEquals(1, found.attachments().size());
        assertEquals("Робота", found.categories().get(0).name());
    }

    @Test
    void databaseSearchAgreesWithInMemoryFilter() {
        List<EmailMessage> all = messages.searchInAccount(account.id(), QueryParser.parse("-zzz"), SortOrder.DATE_DESC);
        for (String query : List.of("звіт", "from:ivan has:attachment", "знижки OR is:important", "-is:unread",
                "category:робота", "subject:листопад OR from:магазин")) {
            List<String> inMemory = all.stream().filter(QueryParser.parse(query)::matches).map(EmailMessage::serverUid).toList();
            assertEquals(inMemory, inAccount(query), query);
        }
    }

    @Test
    void categoryWithSpaceIsFoundWithQuotes() {
        Category personal = categories.save(new Category(null, account.id(), "Мої справи", "#0b8043"));
        categories.assign(find(inbox, "2").id(), personal.id());
        assertEquals(List.of("2"), inInbox("category:\"мої справи\""));
    }
}
