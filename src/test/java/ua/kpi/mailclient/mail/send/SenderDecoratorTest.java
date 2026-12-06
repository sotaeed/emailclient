package ua.kpi.mailclient.mail.send;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ua.kpi.mailclient.domain.Account;
import ua.kpi.mailclient.domain.Address;
import ua.kpi.mailclient.domain.EmailMessage;
import ua.kpi.mailclient.domain.Folder;
import ua.kpi.mailclient.domain.FolderType;
import ua.kpi.mailclient.domain.MessageBuilder;
import ua.kpi.mailclient.domain.MessageState;
import ua.kpi.mailclient.domain.Protocol;
import ua.kpi.mailclient.domain.ServerSettings;
import ua.kpi.mailclient.domain.SortOrder;
import ua.kpi.mailclient.mail.MailException;
import ua.kpi.mailclient.storage.AccountRepository;
import ua.kpi.mailclient.storage.Database;
import ua.kpi.mailclient.storage.FolderRepository;
import ua.kpi.mailclient.storage.MessageRepository;
import ua.kpi.mailclient.storage.TestDatabase;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SenderDecoratorTest {
    private static Database db;
    private final AccountRepository accounts = new AccountRepository(db);
    private final FolderRepository folders = new FolderRepository(db);
    private final MessageRepository messages = new MessageRepository(db);

    private Account account;
    private FakeSender smtp;

    static class FakeSender implements MailSender {
        SendResult result = SendResult.accepted("250 2.0.0 OK");
        int calls;
        EmailMessage last;

        @Override
        public SendResult send(EmailMessage message, Account account) {
            calls++;
            last = message;
            return result;
        }
    }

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
        account = accounts.save(new Account(null, null, "me@gmail.com", "Я",
                new ServerSettings(Protocol.IMAP, "imap.gmail.com", 993),
                new ServerSettings(Protocol.SMTP, "smtp.gmail.com", 465), "EmailClient:me@gmail.com"));
        folders.upsert(new Folder(null, account.id(), "INBOX", "Вхідні", FolderType.INBOX, null));
        smtp = new FakeSender();
    }

    private EmailMessage outgoing() {
        return new MessageBuilder().from(account.address()).to(Address.of("olena@ukr.net"))
                .subject("Привіт").textBody("Текст").messageIdHeader("<m1@gmail.com>")
                .sentAt(Instant.now()).state(MessageState.OUTBOX).build();
    }

    private MailSender chain() {
        return new LoggingSenderDecorator(new DraftOnFailureDecorator(smtp, messages, folders));
    }

    @Test
    void acceptedMessageIsStoredInSentFolder() {
        SendResult r = chain().send(outgoing(), account);
        assertTrue(r.isAccepted());
        assertEquals(1, smtp.calls);
        assertEquals(MessageState.SENT, r.stored().state());
        Folder sent = folders.findByType(account.id(), FolderType.SENT).orElseThrow();
        assertTrue(sent.isLocal(), "немає серверної папки «Надіслані» – створено локальну");
        assertEquals(1, messages.findByFolder(sent.id(), SortOrder.DATE_DESC).size());
    }

    @Test
    void failedMessageIsStoredAsDraft() {
        smtp.result = SendResult.failure(SendResult.Status.FAILED, null,
                new MailException(MailException.Reason.UNREACHABLE, "Немає з'єднання"));
        SendResult r = chain().send(outgoing(), account);
        assertFalse(r.isAccepted());
        assertEquals(MessageState.DRAFT, r.stored().state());
        Folder drafts = folders.findByType(account.id(), FolderType.DRAFTS).orElseThrow();
        EmailMessage draft = messages.findById(r.stored().id()).orElseThrow();
        assertEquals(drafts.id(), draft.folderId());
        assertEquals("olena@ukr.net", draft.to().get(0).email());
        assertTrue(r.describe().contains("Чернетках"));
    }

    @Test
    void uncertainResultIsStoredAsDraftWithWarning() {
        smtp.result = SendResult.failure(SendResult.Status.UNCERTAIN, null,
                new MailException(MailException.Reason.CONNECTION_LOST, "З'єднання перервано"));
        SendResult r = chain().send(outgoing(), account);
        assertEquals(MessageState.DRAFT, r.stored().state());
        assertTrue(r.describe().contains("невідомо"));
    }

    @Test
    void sentDraftMovesToSentFolderWithoutDuplicate() {
        Folder drafts = folders.ensureFolder(account.id(), FolderType.DRAFTS);
        EmailMessage draft = messages.saveLocal(outgoing().toBuilder().folderId(drafts.id()).buildDraft());

        SendResult r = chain().send(draft.toBuilder().state(MessageState.OUTBOX).build(), account);
        assertEquals(draft.id(), r.stored().id());
        assertTrue(messages.findByFolder(drafts.id(), SortOrder.DATE_DESC).isEmpty());
        Folder sent = folders.findByType(account.id(), FolderType.SENT).orElseThrow();
        assertEquals(1, messages.findByFolder(sent.id(), SortOrder.DATE_DESC).size());
    }

    @Test
    void serverCopyOfSentMessageIsAdoptedInsteadOfDuplicated() {
        Folder sent = folders.upsert(new Folder(null, account.id(), "[Gmail]/Sent Mail", "Надіслані", FolderType.SENT, null));
        SendResult r = chain().send(outgoing(), account);
        assertEquals(sent.id(), r.stored().folderId());

        EmailMessage serverCopy = new MessageBuilder().folderId(sent.id()).serverUid("77")
                .messageIdHeader("<m1@gmail.com>").from(account.address()).subject("Привіт")
                .state(MessageState.RECEIVED).bodyLoaded(false).restore();
        assertFalse(messages.insertIfAbsent(serverCopy));
        assertEquals(1, messages.findByFolder(sent.id(), SortOrder.DATE_DESC).size());
        assertTrue(messages.findServerUids(sent.id()).contains("77"));
    }

    @Test
    void loggingDecoratorDoesNotChangeResult() {
        SendResult expected = SendResult.accepted("250 OK");
        smtp.result = expected;
        assertSame(expected, new LoggingSenderDecorator(smtp).send(outgoing(), account));
        assertEquals(1, smtp.calls);
    }
}
