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
import ua.kpi.mailclient.domain.OperationType;
import ua.kpi.mailclient.domain.PendingOperation;
import ua.kpi.mailclient.domain.Protocol;
import ua.kpi.mailclient.domain.ServerSettings;
import ua.kpi.mailclient.domain.SortOrder;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RepositoryTest {
    private static Database db;
    private final AccountRepository accounts = new AccountRepository(db);
    private final FolderRepository folders = new FolderRepository(db);
    private final MessageRepository messages = new MessageRepository(db);
    private final CategoryRepository categories = new CategoryRepository(db);
    private final PendingOperationRepository pending = new PendingOperationRepository(db);

    private Account account;
    private Folder inbox;

    @BeforeAll
    static void openDatabase() {
        db = TestDatabase.open();
    }

    @AfterAll
    static void closeDatabase() {
        TestDatabase.close();
    }

    @BeforeEach
    void cleanAndPrepare() {
        TestDatabase.clear();
        account = accounts.save(new Account(null, null, "me@gmail.com", "Я",
                new ServerSettings(Protocol.IMAP, "imap.gmail.com", 993),
                new ServerSettings(Protocol.SMTP, "smtp.gmail.com", 465), "mailclient:me@gmail.com"));
        inbox = folders.upsert(new Folder(null, account.id(), "INBOX", "Вхідні", FolderType.INBOX, null));
    }

    private EmailMessage received(String uid, String subject, long sentAt) {
        return new MessageBuilder()
                .folderId(inbox.id()).serverUid(uid)
                .from(Address.parse("Іван <ivan@ukr.net>"))
                .to(Address.of("me@gmail.com")).cc(Address.of("olena@gmail.com"))
                .subject(subject).textBody("Текст")
                .sentAt(Instant.ofEpochMilli(sentAt))
                .state(MessageState.RECEIVED)
                .attachment(new Attachment(null, "звіт.pdf", "application/pdf", 1024, "2", null))
                .restore();
    }

    @Test
    void accountIsSavedAndFound() {
        assertEquals("Я", accounts.findByEmail("ME@gmail.com").orElseThrow().displayName());
        assertEquals(1, accounts.findAll().size());
    }

    @Test
    void folderUpsertKeepsId() {
        Folder again = folders.upsert(new Folder(null, account.id(), "INBOX", "Вхідні листи", FolderType.INBOX, null));
        assertEquals(inbox.id(), again.id());
        assertEquals("Вхідні листи", folders.findById(inbox.id()).orElseThrow().displayName());
    }

    @Test
    void duplicateMessageIsNotInserted() {
        assertTrue(messages.insertIfAbsent(received("1", "Перший", 1000)));
        assertFalse(messages.insertIfAbsent(received("1", "Перший", 1000)));
        assertEquals(Set.of("1"), messages.findServerUids(inbox.id()));
    }

    @Test
    void folderListIsSortedByDate() {
        messages.insertIfAbsent(received("1", "Старий", 1000));
        messages.insertIfAbsent(received("2", "Новий", 2000));
        List<EmailMessage> list = messages.findByFolder(inbox.id(), SortOrder.DATE_DESC);
        assertEquals(List.of("Новий", "Старий"), list.stream().map(EmailMessage::subject).toList());
        assertEquals("ivan@ukr.net", list.get(0).from().email());
        assertTrue(list.get(0).hasAttachments());
    }

    @Test
    void fullMessageHasRecipientsAndAttachments() {
        messages.insertIfAbsent(received("1", "Лист", 1000));
        long id = messages.findByFolder(inbox.id(), SortOrder.DATE_DESC).get(0).id();
        EmailMessage m = messages.findById(id).orElseThrow();
        assertEquals(List.of(Address.of("me@gmail.com")), m.to());
        assertEquals(List.of(Address.of("olena@gmail.com")), m.cc());
        assertEquals("звіт.pdf", m.attachments().get(0).fileName());
    }

    @Test
    void draftIsInsertedAndUpdated() {
        Folder drafts = folders.upsert(new Folder(null, account.id(), "Drafts", "Чернетки", FolderType.DRAFTS, null));
        EmailMessage draft = messages.saveLocal(new MessageBuilder().folderId(drafts.id())
                .from(account.address()).subject("Чернетка").buildDraft());
        messages.saveLocal(draft.toBuilder().to(Address.of("a@b.ua")).subject("Чернетка 2").restore());
        EmailMessage stored = messages.findById(draft.id()).orElseThrow();
        assertEquals("Чернетка 2", stored.subject());
        assertEquals(1, stored.to().size());
    }

    @Test
    void flagsAndCategoriesAreUpdated() {
        messages.insertIfAbsent(received("1", "Лист", 1000));
        EmailMessage m = messages.findByFolder(inbox.id(), SortOrder.DATE_DESC).get(0);
        assertEquals(1, messages.countUnread(inbox.id()));
        messages.updateFlags(m.withRead(true).withImportance(Importance.HIGH));
        Category work = categories.save(new Category(null, account.id(), "Робота", "#FF0000"));
        categories.assign(m.id(), work.id());
        EmailMessage stored = messages.findById(m.id()).orElseThrow();
        assertTrue(stored.isRead());
        assertEquals(Importance.HIGH, stored.importance());
        assertEquals(List.of("Робота"), stored.categories().stream().map(Category::name).toList());
        assertEquals(0, messages.countUnread(inbox.id()));
    }

    @Test
    void pendingOperationsBelongToAccount() {
        messages.insertIfAbsent(received("1", "Лист", 1000));
        long id = messages.findByFolder(inbox.id(), SortOrder.DATE_DESC).get(0).id();
        PendingOperation op = pending.enqueue(PendingOperation.of(id, OperationType.MARK_READ, null));
        assertEquals(1, pending.findByAccount(account.id()).size());
        pending.remove(op.id());
        assertTrue(pending.findByAccount(account.id()).isEmpty());
    }

    @Test
    void deletingAccountRemovesEverything() {
        messages.insertIfAbsent(received("1", "Лист", 1000));
        accounts.delete(account.id());
        assertTrue(folders.findByAccount(account.id()).isEmpty());
        assertTrue(messages.findServerUids(inbox.id()).isEmpty());
    }
}
