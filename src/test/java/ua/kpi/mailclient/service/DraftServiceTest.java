package ua.kpi.mailclient.service;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ua.kpi.mailclient.domain.Account;
import ua.kpi.mailclient.domain.Address;
import ua.kpi.mailclient.domain.EmailMessage;
import ua.kpi.mailclient.domain.Folder;
import ua.kpi.mailclient.domain.FolderType;
import ua.kpi.mailclient.domain.Importance;
import ua.kpi.mailclient.domain.MessageBuilder;
import ua.kpi.mailclient.domain.MessageState;
import ua.kpi.mailclient.domain.Protocol;
import ua.kpi.mailclient.domain.ServerSettings;
import ua.kpi.mailclient.domain.SortOrder;
import ua.kpi.mailclient.storage.AccountRepository;
import ua.kpi.mailclient.storage.Database;
import ua.kpi.mailclient.storage.FolderRepository;
import ua.kpi.mailclient.storage.MessageRepository;
import ua.kpi.mailclient.storage.TestDatabase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DraftServiceTest {
    private static Database db;
    private final AccountRepository accounts = new AccountRepository(db);
    private final FolderRepository folders = new FolderRepository(db);
    private final MessageRepository messages = new MessageRepository(db);

    private BackgroundExecutor executor;
    private DraftService drafts;
    private Account account;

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
        executor = new BackgroundExecutor();
        drafts = new DraftService(messages, folders, executor);
        account = accounts.save(new Account(null, null, "me@ukr.net", "",
                new ServerSettings(Protocol.IMAP, "imap.ukr.net", 993),
                new ServerSettings(Protocol.SMTP, "smtp.ukr.net", 465), "EmailClient:me@ukr.net"));
    }

    @AfterEach
    void stop() {
        executor.close();
    }

    @Test
    void draftIsSavedAndUpdatedInPlace() {
        EmailMessage first = drafts.save(account, new MessageBuilder().to(Address.of("olena@gmail.com"))
                .subject("Чернетка").textBody("Початок").importance(Importance.HIGH));
        Folder folder = folders.findByType(account.id(), FolderType.DRAFTS).orElseThrow();
        assertEquals(folder.id(), first.folderId());
        assertEquals(MessageState.DRAFT, first.state());

        EmailMessage second = drafts.save(account, drafts.edit(messages.findById(first.id()).orElseThrow())
                .textBody("Початок і продовження"));
        assertEquals(first.id(), second.id());
        var list = messages.findByFolder(folder.id(), SortOrder.DATE_DESC);
        assertEquals(1, list.size());
        EmailMessage stored = messages.findById(first.id()).orElseThrow();
        assertEquals("Початок і продовження", stored.textBody());
        assertEquals(Importance.HIGH, stored.importance());
        assertEquals("olena@gmail.com", stored.to().get(0).email());
    }

    @Test
    void draftWithoutRecipientsCanBeSaved() {
        EmailMessage d = drafts.save(account, new MessageBuilder().subject("Ідея"));
        assertTrue(d.to().isEmpty());
        assertEquals("Ідея", messages.findById(d.id()).orElseThrow().subject());
    }

    @Test
    void serverDraftIsEditedAsNewLocalDraft() {
        Folder serverDrafts = folders.upsert(new Folder(null, account.id(), "Drafts", "Чернетки", FolderType.DRAFTS, null));
        messages.insertIfAbsent(new MessageBuilder().folderId(serverDrafts.id()).serverUid("15")
                .subject("З вебінтерфейсу").state(MessageState.DRAFT).restore());
        EmailMessage server = messages.findByFolder(serverDrafts.id(), SortOrder.DATE_DESC).get(0);

        MessageBuilder b = drafts.edit(server);
        EmailMessage local = drafts.save(account, b.textBody("Змінено"));
        assertTrue(local.id() != server.id().longValue());
        assertNull(local.serverUid());
        assertEquals(2, messages.findByFolder(serverDrafts.id(), SortOrder.DATE_DESC).size());
    }

    @Test
    void draftCanBeDeleted() {
        EmailMessage d = drafts.save(account, new MessageBuilder().subject("Видалити"));
        drafts.delete(d);
        assertTrue(messages.findById(d.id()).isEmpty());
    }
}
