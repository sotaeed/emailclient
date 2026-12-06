package ua.kpi.mailclient.mail.receive;

import jakarta.mail.MessagingException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ua.kpi.mailclient.domain.Account;
import ua.kpi.mailclient.domain.EmailMessage;
import ua.kpi.mailclient.domain.Folder;
import ua.kpi.mailclient.domain.FolderType;
import ua.kpi.mailclient.domain.OperationType;
import ua.kpi.mailclient.domain.PendingOperation;
import ua.kpi.mailclient.domain.Protocol;
import ua.kpi.mailclient.domain.ServerSettings;
import ua.kpi.mailclient.domain.SortOrder;
import ua.kpi.mailclient.domain.SyncState;
import ua.kpi.mailclient.mail.MailException;
import ua.kpi.mailclient.storage.AccountRepository;
import ua.kpi.mailclient.storage.Database;
import ua.kpi.mailclient.storage.FolderRepository;
import ua.kpi.mailclient.storage.MessageRepository;
import ua.kpi.mailclient.storage.PendingOperationRepository;
import ua.kpi.mailclient.storage.TestDatabase;

import java.net.ConnectException;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MailReceiverTest {
    private static Database db;
    private final AccountRepository accounts = new AccountRepository(db);
    private final FolderRepository folders = new FolderRepository(db);
    private final MessageRepository messages = new MessageRepository(db);
    private final PendingOperationRepository pending = new PendingOperationRepository(db);

    private Account account;
    private Folder inbox;
    private FakeMailReceiver receiver;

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
        inbox = folders.upsert(new Folder(null, account.id(), "INBOX", "Вхідні", FolderType.INBOX, null));
        receiver = new FakeMailReceiver(messages, folders, pending);
    }

    private EmailMessage only() {
        List<EmailMessage> list = messages.findByFolder(inbox.id(), SortOrder.DATE_DESC);
        assertEquals(1, list.size());
        return list.get(0);
    }

    @Test
    void newMessagesAreSavedOnceAndConnectionIsAlwaysClosed() {
        receiver.put("INBOX", "1", "Перший");
        receiver.put("INBOX", "2", "Другий");
        receiver.put("INBOX", "3", "Третій");

        SyncResult first = receiver.synchronize(account, inbox);
        assertEquals(3, first.added());
        assertEquals(Set.of("1", "2", "3"), messages.findServerUids(inbox.id()));

        SyncResult second = receiver.synchronize(account, inbox);
        assertEquals(0, second.added());
        assertTrue(receiver.lastFetched.isEmpty());
        assertEquals(2, receiver.opened);
        assertEquals(2, receiver.closed);
    }

    @Test
    void newestMessagesAreFetchedFirstWhenThereAreTooMany() {
        int total = MailReceiver.MAX_NEW_PER_SYNC + 5;
        for (int i = 1; i <= total; i++) {
            receiver.put("INBOX", Integer.toString(i), "Лист " + i);
        }
        SyncResult first = receiver.synchronize(account, inbox);
        assertEquals(MailReceiver.MAX_NEW_PER_SYNC, first.added());
        assertEquals(5, first.postponed());
        assertEquals("6", receiver.lastFetched.get(0));
        assertEquals(Integer.toString(total), receiver.lastFetched.get(receiver.lastFetched.size() - 1));

        SyncResult second = receiver.synchronize(account, inbox);
        assertEquals(5, second.added());
        assertEquals(0, second.postponed());
        assertEquals(total, messages.findServerUids(inbox.id()).size());
    }

    @Test
    void messagesDeletedOnServerAreRemovedLocally() {
        receiver.put("INBOX", "1", "Перший");
        receiver.put("INBOX", "2", "Другий");
        receiver.put("INBOX", "3", "Третій");
        receiver.synchronize(account, inbox);

        receiver.remove("INBOX", "2");
        SyncResult r = receiver.synchronize(account, inbox);
        assertEquals(1, r.removed());
        assertEquals(Set.of("1", "3"), messages.findServerUids(inbox.id()));
    }

    @Test
    void messagesWithUnconfirmedChangesAreNotRemoved() {
        receiver.put("INBOX", "1", "Перший");
        receiver.synchronize(account, inbox);
        EmailMessage m = only();
        messages.updateFlags(m.toBuilder().read(true).syncState(SyncState.PENDING).restore());

        receiver.remove("INBOX", "1");
        SyncResult r = receiver.synchronize(account, inbox);
        assertEquals(0, r.removed());
        assertEquals(Set.of("1"), messages.findServerUids(inbox.id()));
    }

    @Test
    void pop3StyleReceiverKeepsLocalCopies() {
        receiver.mirror = false;
        receiver.put("INBOX", "1", "Перший");
        receiver.synchronize(account, inbox);
        receiver.remove("INBOX", "1");

        SyncResult r = receiver.synchronize(account, inbox);
        assertEquals(0, r.removed());
        assertEquals(Set.of("1"), messages.findServerUids(inbox.id()));
    }

    @Test
    void confirmedOperationsLeaveTheQueueAndMessageBecomesSynced() {
        receiver.put("INBOX", "1", "Перший");
        receiver.synchronize(account, inbox);
        EmailMessage m = only();
        messages.updateFlags(m.toBuilder().read(true).syncState(SyncState.PENDING).restore());
        pending.enqueue(PendingOperation.of(m.id(), OperationType.MARK_READ, null));

        SyncResult r = receiver.synchronize(account, inbox);
        assertEquals(1, r.pushed());
        assertEquals(1, receiver.lastPushed.size());
        assertTrue(pending.findByAccount(account.id()).isEmpty());
        EmailMessage after = messages.findById(m.id()).orElseThrow();
        assertEquals(SyncState.SYNCED, after.syncState());
        assertTrue(after.isRead());
    }

    @Test
    void unconfirmedOperationsStayInTheQueue() {
        receiver.confirmOperations = false;
        receiver.put("INBOX", "1", "Перший");
        receiver.synchronize(account, inbox);
        EmailMessage m = only();
        messages.updateFlags(m.toBuilder().read(true).syncState(SyncState.PENDING).restore());
        pending.enqueue(PendingOperation.of(m.id(), OperationType.MARK_READ, null));

        SyncResult r = receiver.synchronize(account, inbox);
        assertEquals(0, r.pushed());
        List<PendingOperation> left = pending.findByAccount(account.id());
        assertEquals(1, left.size());
        assertEquals(1, left.get(0).attempts());
        assertEquals(SyncState.PENDING, messages.findById(m.id()).orElseThrow().syncState());
    }

    @Test
    void connectionErrorIsTranslatedAndConnectionIsClosed() {
        receiver.connectFailure = new MessagingException("connect failed", new ConnectException("Connection refused"));
        MailException e = assertThrows(MailException.class, () -> receiver.synchronize(account, inbox));
        assertEquals(MailException.Reason.UNREACHABLE, e.reason());
        assertTrue(e.isNetworkProblem());
        assertEquals(1, receiver.closed);
    }

    @Test
    void operationRejectedTooManyTimesIsDropped() {
        receiver.confirmOperations = false;
        receiver.put("INBOX", "1", "Перший");
        receiver.synchronize(account, inbox);
        EmailMessage m = only();
        PendingOperation op = pending.enqueue(PendingOperation.of(m.id(), OperationType.MARK_READ, null));
        for (int i = 0; i < MailReceiver.MAX_ATTEMPTS - 1; i++) {
            pending.incrementAttempts(op.id());
        }
        receiver.synchronize(account, inbox);
        assertTrue(pending.findByAccount(account.id()).isEmpty());
        assertEquals(SyncState.SYNCED, messages.findById(m.id()).orElseThrow().syncState());
    }

    @Test
    void unexpectedLibraryErrorBecomesServerError() {
        receiver.listFailure = new NullPointerException("Cannot read field \"src\" because \"cuid\" is null");
        MailException e = assertThrows(MailException.class, () -> receiver.synchronize(account, inbox));
        assertEquals(MailException.Reason.SERVER, e.reason());
        assertEquals(1, receiver.closed);
    }
}
