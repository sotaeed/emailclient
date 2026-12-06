package ua.kpi.mailclient.service;

import jakarta.mail.MessagingException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ua.kpi.mailclient.autoconfig.ConnectionTester;
import ua.kpi.mailclient.autoconfig.ProviderRegistry;
import ua.kpi.mailclient.domain.Account;
import ua.kpi.mailclient.domain.EmailMessage;
import ua.kpi.mailclient.domain.Folder;
import ua.kpi.mailclient.domain.FolderType;
import ua.kpi.mailclient.domain.MessageBuilder;
import ua.kpi.mailclient.domain.MessageState;
import ua.kpi.mailclient.domain.OperationType;
import ua.kpi.mailclient.domain.PendingOperation;
import ua.kpi.mailclient.domain.Protocol;
import ua.kpi.mailclient.domain.ServerSettings;
import ua.kpi.mailclient.domain.SortOrder;
import ua.kpi.mailclient.domain.SyncState;
import ua.kpi.mailclient.mail.MailException;
import ua.kpi.mailclient.mail.receive.FakeMailReceiver;
import ua.kpi.mailclient.mail.receive.MailReceiver;
import ua.kpi.mailclient.mail.receive.MailReceiverFactory;
import ua.kpi.mailclient.security.InMemoryCredentialStore;
import ua.kpi.mailclient.storage.AccountRepository;
import ua.kpi.mailclient.storage.AttachmentFileStore;
import ua.kpi.mailclient.storage.Database;
import ua.kpi.mailclient.storage.FolderRepository;
import ua.kpi.mailclient.storage.MessageRepository;
import ua.kpi.mailclient.storage.PendingOperationRepository;
import ua.kpi.mailclient.storage.TestDatabase;

import java.net.ConnectException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SyncServiceTest {
    private static Database db;
    private final AccountRepository accounts = new AccountRepository(db);
    private final FolderRepository folders = new FolderRepository(db);
    private final MessageRepository messages = new MessageRepository(db);
    private final PendingOperationRepository pending = new PendingOperationRepository(db);

    private BackgroundExecutor executor;
    private AccountService accountService;
    private FakeMailReceiver receiver;
    private SyncService sync;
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
        accountService = new AccountService(accounts, folders, new ProviderRegistry(db), new ConnectionTester(),
                new InMemoryCredentialStore());
        receiver = new FakeMailReceiver(messages, folders, pending);
        MailReceiverFactory factory = new MailReceiverFactory(messages, folders, pending,
                new AttachmentFileStore(Path.of("unused")), a -> "secret".toCharArray()) {
            @Override
            public MailReceiver forAccount(Account a) {
                return receiver;
            }
        };
        sync = new SyncService(accountService, folders, messages, pending, factory, executor);
        account = accountService.addAccount(account("me@gmail.com", Protocol.IMAP), "secret".toCharArray());
    }

    @AfterEach
    void stopExecutor() {
        executor.close();
    }

    private static Account account(String email, Protocol protocol) {
        return new Account(null, null, email, "",
                new ServerSettings(protocol, protocol == Protocol.IMAP ? "imap.gmail.com" : "pop.gmail.com",
                        protocol == Protocol.IMAP ? 993 : 995),
                new ServerSettings(Protocol.SMTP, "smtp.gmail.com", 465), AccountService.credentialKeyFor(email));
    }

    private Folder remote(String serverName, String displayName, FolderType type) {
        return new Folder(null, account.id(), serverName, displayName, type, null);
    }

    private Folder inbox(Account a) {
        return folders.findByType(a.id(), FolderType.INBOX).orElseThrow();
    }

    private Map<String, Folder> foldersByName() {
        return folders.findByAccount(account.id()).stream().collect(Collectors.toMap(Folder::serverName, f -> f));
    }

    @Test
    void accountSyncDiscoversFoldersAndDownloadsMailFromAllOfThem() {
        receiver.remoteFolders.addAll(List.of(
                remote("INBOX", "Вхідні", FolderType.INBOX),
                remote("[Gmail]/Sent Mail", "Надіслані", FolderType.SENT),
                remote("Робота", "Робота", FolderType.CUSTOM)));
        receiver.put("INBOX", "1", "Перший");
        receiver.put("INBOX", "2", "Другий");
        receiver.put("[Gmail]/Sent Mail", "7", "Відповідь");

        AccountSyncResult result = sync.synchronizeAccount(account);
        assertTrue(result.isOk());
        assertEquals(3, result.added());
        Map<String, Folder> map = foldersByName();
        assertEquals(3, map.size());
        assertEquals(FolderType.SENT, map.get("[Gmail]/Sent Mail").type());
        assertEquals(1, messages.findByFolder(map.get("[Gmail]/Sent Mail").id(), SortOrder.DATE_DESC).size());
    }

    @Test
    void foldersDeletedOnServerAreRemovedLocallyExceptInbox() {
        receiver.remoteFolders.addAll(List.of(remote("INBOX", "Вхідні", FolderType.INBOX), remote("Робота", "Робота", FolderType.CUSTOM)));
        sync.synchronizeAccount(account);
        assertTrue(foldersByName().containsKey("Робота"));

        receiver.remoteFolders.clear();
        receiver.remoteFolders.add(remote("Архів", "Архів", FolderType.CUSTOM));
        sync.synchronizeAccount(account);
        Map<String, Folder> map = foldersByName();
        assertFalse(map.containsKey("Робота"));
        assertTrue(map.containsKey("INBOX"));
        assertTrue(map.containsKey("Архів"));
    }

    @Test
    void localFoldersOfPop3AccountAreNeitherSyncedNorRemoved() {
        Account pop3 = accountService.addAccount(account("pop@gmail.com", Protocol.POP3), "secret".toCharArray());
        receiver.put("INBOX", "1", "Перший");
        receiver.opened = 0;

        AccountSyncResult result = sync.synchronizeAccount(pop3);
        assertTrue(result.isOk());
        assertEquals(1, result.added());
        assertEquals(1, receiver.opened);
        assertEquals(4, folders.findByAccount(pop3.id()).size());
    }

    @Test
    void networkErrorStopsAccountSyncAndIsReported() {
        receiver.connectFailure = new MessagingException("connect failed", new ConnectException("Connection refused"));
        AccountSyncResult result = sync.synchronizeAccount(account);
        assertFalse(result.isOk());
        assertNotNull(result.error());
        assertEquals(MailException.Reason.UNREACHABLE, result.error().reason());
    }

    @Test
    void serverErrorInOneFolderDoesNotStopOthers() {
        receiver.remoteFolders.addAll(List.of(remote("INBOX", "Вхідні", FolderType.INBOX), remote("Робота", "Робота", FolderType.CUSTOM)));
        receiver.failingFolders.add("Робота");
        receiver.put("INBOX", "1", "Перший");

        AccountSyncResult result = sync.synchronizeAccount(account);
        assertNull(result.error());
        assertEquals(1, result.warnings().size());
        assertTrue(result.warnings().get(0).startsWith("Робота"));
        assertEquals(1, result.added());
    }

    @Test
    void synchronizeAllCoversEveryAccount() {
        accountService.addAccount(account("second@gmail.com", Protocol.IMAP), "secret".toCharArray());
        List<AccountSyncResult> results = sync.synchronizeAll();
        assertEquals(2, results.size());
        assertFalse(sync.isSyncing());
    }

    @Test
    void openingMessageLoadsBodyAndQueuesReadFlagForServer() {
        receiver.put("INBOX", "1", "Перший");
        sync.synchronizeFolder(account, inbox(account));
        EmailMessage m = messages.findByFolder(inbox(account).id(), SortOrder.DATE_DESC).get(0);
        assertFalse(m.isBodyLoaded());

        OpenedMessage opened = sync.open(account, m);
        assertNull(opened.bodyError());
        assertEquals("Текст листа", opened.message().textBody());
        assertTrue(opened.message().isRead());
        assertEquals(1, opened.message().to().size());

        EmailMessage stored = messages.findById(m.id()).orElseThrow();
        assertTrue(stored.isBodyLoaded());
        assertTrue(stored.isRead());
        assertEquals(SyncState.PENDING, stored.syncState());
        List<PendingOperation> ops = pending.findByAccount(account.id());
        assertEquals(1, ops.size());
        assertEquals(OperationType.MARK_READ, ops.get(0).type());
    }

    @Test
    void messageOpenedWithoutNetworkStaysUnread() {
        receiver.put("INBOX", "1", "Перший");
        sync.synchronizeFolder(account, inbox(account));
        EmailMessage m = messages.findByFolder(inbox(account).id(), SortOrder.DATE_DESC).get(0);
        receiver.bodyFailure = new MailException(MailException.Reason.UNREACHABLE, "Немає з'єднання");

        OpenedMessage opened = sync.open(account, m);
        assertNotNull(opened.bodyError());
        assertFalse(opened.message().isRead());
        assertTrue(pending.findByAccount(account.id()).isEmpty());
    }

    @Test
    void markingPop3MessageDoesNotQueueServerOperation() {
        Account pop3 = accountService.addAccount(account("pop@gmail.com", Protocol.POP3), "secret".toCharArray());
        messages.insertIfAbsent(new MessageBuilder().folderId(inbox(pop3).id()).serverUid("UIDL-1")
                .subject("POP3").state(MessageState.RECEIVED).bodyLoaded(true).restore());
        EmailMessage m = messages.findByFolder(inbox(pop3).id(), SortOrder.DATE_DESC).get(0);

        EmailMessage read = sync.markRead(pop3, m, true);
        assertTrue(read.isRead());
        assertEquals(SyncState.SYNCED, read.syncState());
        assertTrue(pending.findByAccount(pop3.id()).isEmpty());
        assertTrue(messages.findById(m.id()).orElseThrow().isRead());
    }

    private EmailMessage syncedInboxMessage(String uid) {
        receiver.put("INBOX", uid, "Лист " + uid);
        sync.synchronizeFolder(account, inbox(account));
        return messages.findByFolder(inbox(account).id(), SortOrder.DATE_DESC).stream()
                .filter(m -> uid.equals(m.serverUid())).findFirst().orElseThrow();
    }

    @Test
    void imapMoveIsVisibleImmediatelyAndQueuedForServer() {
        EmailMessage m = syncedInboxMessage("1");
        Folder work = folders.upsert(remote("Робота", "Робота", FolderType.CUSTOM));

        assertEquals(1, sync.move(account, List.of(m), work));
        EmailMessage moved = messages.findById(m.id()).orElseThrow();
        assertEquals(work.id(), moved.folderId());
        assertNull(moved.serverUid(), "UID дійсний лише в папці-джерелі");
        assertEquals(SyncState.PENDING, moved.syncState());
        List<PendingOperation> ops = pending.findByAccount(account.id());
        assertEquals(1, ops.size());
        assertEquals((long) inbox(account).id(), ops.get(0).moveSource().orElseThrow().folderId());
        assertEquals("1", ops.get(0).moveSource().orElseThrow().serverUid());

        receiver.remove("INBOX", "1");
        sync.synchronizeFolder(account, inbox(account));
        assertTrue(pending.findByAccount(account.id()).isEmpty());
        assertTrue(messages.findByFolder(inbox(account).id(), SortOrder.DATE_DESC).isEmpty());
        assertEquals(work.id(), messages.findById(m.id()).orElseThrow().folderId());
    }

    @Test
    void movingBackCancelsTheOperation() {
        EmailMessage m = syncedInboxMessage("1");
        Folder work = folders.upsert(remote("Робота", "Робота", FolderType.CUSTOM));
        sync.move(account, List.of(m), work);
        sync.move(account, List.of(messages.findById(m.id()).orElseThrow()), inbox(account));

        EmailMessage back = messages.findById(m.id()).orElseThrow();
        assertEquals(inbox(account).id(), back.folderId());
        assertEquals("1", back.serverUid());
        assertEquals(SyncState.SYNCED, back.syncState());
        assertTrue(pending.findByAccount(account.id()).isEmpty());
    }

    @Test
    void secondMoveKeepsOriginalServerLocation() {
        EmailMessage m = syncedInboxMessage("1");
        Folder work = folders.upsert(remote("Робота", "Робота", FolderType.CUSTOM));
        Folder archive = folders.upsert(remote("Архів", "Архів", FolderType.CUSTOM));
        sync.move(account, List.of(m), work);
        sync.move(account, List.of(messages.findById(m.id()).orElseThrow()), archive);

        List<PendingOperation> ops = pending.findByAccount(account.id());
        assertEquals(1, ops.size());
        assertEquals((long) inbox(account).id(), ops.get(0).moveSource().orElseThrow().folderId());
        assertEquals(archive.id(), messages.findById(m.id()).orElseThrow().folderId());
    }

    @Test
    void movedMessageIsMatchedByMessageIdWhenServerDoesNotReportNewUid() {
        receiver.messageIds.put("1", "<moved@ukr.net>");
        EmailMessage m = syncedInboxMessage("1");
        Folder work = folders.upsert(remote("Робота", "Робота", FolderType.CUSTOM));
        sync.move(account, List.of(m), work);
        sync.pushChanges(account);

        // Сервер переніс лист і присвоїв йому новий UID 40, але не повідомив його.
        receiver.remove("INBOX", "1");
        receiver.put("Робота", "40", "Лист 1");
        receiver.messageIds.put("40", "<moved@ukr.net>");
        sync.synchronizeFolder(account, work);

        List<EmailMessage> inWork = messages.findByFolder(work.id(), SortOrder.DATE_DESC);
        assertEquals(1, inWork.size());
        assertEquals(m.id(), inWork.get(0).id());
        assertEquals("40", inWork.get(0).serverUid());
    }

    @Test
    void imapMessagesCannotBeMovedToLocalFolder() {
        EmailMessage m = syncedInboxMessage("1");
        Folder local = folders.ensureFolder(account.id(), FolderType.TRASH);
        assertTrue(local.isLocal());
        assertFalse(sync.canMoveTo(account, local));
        assertTrue(sync.trashFolder(account).isEmpty(), "у IMAP використовується лише серверна папка «Видалені»");
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> sync.move(account, List.of(m), local));

        Folder serverTrash = folders.upsert(remote("Trash", "Видалені", FolderType.TRASH));
        assertTrue(sync.trashFolder(account).isPresent());
        assertEquals(serverTrash.serverName(), sync.trashFolder(account).get().serverName());
    }

    @Test
    void pop3MessageMovedLocallyIsNotDownloadedAgain() {
        Account pop3 = accountService.addAccount(account("pop@gmail.com", Protocol.POP3), "secret".toCharArray());
        receiver.accountWide = true;
        receiver.put("INBOX", "1", "POP3");
        sync.synchronizeFolder(pop3, inbox(pop3));
        EmailMessage m = messages.findByFolder(inbox(pop3).id(), SortOrder.DATE_DESC).get(0);
        Folder trash = sync.trashFolder(pop3).orElseThrow();

        sync.move(pop3, List.of(m), trash);
        assertTrue(pending.findByAccount(pop3.id()).isEmpty());
        assertEquals("1", messages.findById(m.id()).orElseThrow().serverUid());

        assertEquals(0, sync.synchronizeFolder(pop3, inbox(pop3)).added());
        assertTrue(messages.findByFolder(inbox(pop3).id(), SortOrder.DATE_DESC).isEmpty());
    }

    @Test
    void permanentDeletionHappensOnServerFirst() {
        EmailMessage m = syncedInboxMessage("1");
        assertEquals(1, sync.deletePermanently(account, List.of(m)));
        assertEquals(List.of("1"), receiver.deletedUids);
        assertTrue(messages.findById(m.id()).isEmpty());
    }

    @Test
    void failedServerDeletionKeepsLocalCopy() {
        EmailMessage m = syncedInboxMessage("1");
        receiver.deleteFailure = new MailException(MailException.Reason.UNREACHABLE, "Немає з'єднання");
        org.junit.jupiter.api.Assertions.assertThrows(MailException.class,
                () -> sync.deletePermanently(account, List.of(m)));
        assertTrue(messages.findById(m.id()).isPresent());
    }

    @Test
    void localDraftIsDeletedWithoutServer() {
        Folder drafts = folders.ensureFolder(account.id(), FolderType.DRAFTS);
        EmailMessage draft = messages.saveLocal(new MessageBuilder().folderId(drafts.id()).subject("Чернетка").buildDraft());
        assertEquals(1, sync.deletePermanently(account, List.of(draft)));
        assertTrue(receiver.deletedUids.isEmpty());
        assertTrue(messages.findById(draft.id()).isEmpty());
    }

    @Test
    void duplicateInboxWithOtherSpellingIsRemoved() {
        Folder duplicate = folders.upsert(remote("Inbox", "Вхідні", FolderType.INBOX));
        receiver.remoteFolders.addAll(List.of(remote("INBOX", "Вхідні", FolderType.INBOX),
                remote("Spam", "Спам", FolderType.CUSTOM)));
        sync.synchronizeAccount(account);

        Map<String, Folder> map = foldersByName();
        assertTrue(map.containsKey("INBOX"));
        assertFalse(map.containsKey("Inbox"));
        assertTrue(folders.findById(duplicate.id()).isEmpty());
    }
}
