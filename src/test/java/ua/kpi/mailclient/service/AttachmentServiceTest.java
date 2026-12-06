package ua.kpi.mailclient.service;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ua.kpi.mailclient.domain.Account;
import ua.kpi.mailclient.domain.Attachment;
import ua.kpi.mailclient.domain.EmailMessage;
import ua.kpi.mailclient.domain.Folder;
import ua.kpi.mailclient.domain.FolderType;
import ua.kpi.mailclient.domain.MessageBuilder;
import ua.kpi.mailclient.domain.MessageState;
import ua.kpi.mailclient.domain.Protocol;
import ua.kpi.mailclient.domain.ServerSettings;
import ua.kpi.mailclient.domain.SortOrder;
import ua.kpi.mailclient.mail.receive.FakeMailReceiver;
import ua.kpi.mailclient.mail.receive.MailReceiver;
import ua.kpi.mailclient.mail.receive.MailReceiverFactory;
import ua.kpi.mailclient.storage.AccountRepository;
import ua.kpi.mailclient.storage.AttachmentFileStore;
import ua.kpi.mailclient.storage.AttachmentRepository;
import ua.kpi.mailclient.storage.Database;
import ua.kpi.mailclient.storage.FolderRepository;
import ua.kpi.mailclient.storage.MessageRepository;
import ua.kpi.mailclient.storage.PendingOperationRepository;
import ua.kpi.mailclient.storage.TestDatabase;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AttachmentServiceTest {
    private static Database db;
    private final AccountRepository accounts = new AccountRepository(db);
    private final FolderRepository folders = new FolderRepository(db);
    private final MessageRepository messages = new MessageRepository(db);
    private final AttachmentRepository attachmentRepository = new AttachmentRepository(db);
    private final PendingOperationRepository pending = new PendingOperationRepository(db);

    private BackgroundExecutor executor;
    private FakeMailReceiver receiver;
    private AttachmentService service;
    private Account account;
    private EmailMessage message;
    private Path dir;

    @BeforeAll
    static void openDatabase() {
        db = TestDatabase.open();
    }

    @AfterAll
    static void closeDatabase() {
        TestDatabase.close();
    }

    @BeforeEach
    void prepare() throws IOException {
        TestDatabase.clear();
        dir = Files.createTempDirectory("attachment-service-test");
        executor = new BackgroundExecutor();
        receiver = new FakeMailReceiver(messages, folders, pending);
        receiver.downloadDir = dir;
        MailReceiverFactory factory = new MailReceiverFactory(messages, folders, pending,
                new AttachmentFileStore(dir), a -> "secret".toCharArray()) {
            @Override
            public MailReceiver forAccount(Account a) {
                return receiver;
            }
        };
        service = new AttachmentService(attachmentRepository, folders, factory, executor);
        account = accounts.save(new Account(null, null, "me@gmail.com", "",
                new ServerSettings(Protocol.IMAP, "imap.gmail.com", 993),
                new ServerSettings(Protocol.SMTP, "smtp.gmail.com", 465), "EmailClient:me@gmail.com"));
        Folder inbox = folders.upsert(new Folder(null, account.id(), "INBOX", "Вхідні", FolderType.INBOX, null));
        messages.insertIfAbsent(new MessageBuilder().folderId(inbox.id()).serverUid("5").subject("З вкладеннями")
                .attachment(new Attachment(null, "звіт.pdf", "application/pdf", 100, "1", null))
                .attachment(new Attachment(null, "фото.jpg", "image/jpeg", 200, "2", null))
                .state(MessageState.RECEIVED).restore());
        message = messages.findById(messages.findByFolder(inbox.id(), SortOrder.DATE_DESC).get(0).id()).orElseThrow();
    }

    @AfterEach
    void cleanUp() throws IOException {
        executor.close();
        try (var files = Files.walk(dir)) {
            files.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        }
    }

    @Test
    void attachmentIsDownloadedOnceAndCopiedToChosenFile() throws IOException {
        Attachment pdf = message.attachments().get(0);
        Path target = dir.resolve("мій звіт.pdf");
        service.saveTo(account, message, pdf, target);
        assertEquals("вміст звіт.pdf", Files.readString(target));
        assertEquals(1, receiver.downloads);

        // Шлях до завантаженого файлу збережено в базі – повторно із сервера не завантажується.
        EmailMessage reloaded = messages.findById(message.id()).orElseThrow();
        assertTrue(reloaded.attachments().get(0).isDownloaded());
        service.saveTo(account, reloaded, reloaded.attachments().get(0), dir.resolve("копія.pdf"));
        assertEquals(1, receiver.downloads);
    }

    @Test
    void allAttachmentsAreDownloadedForForwarding() {
        EmailMessage local = service.downloadAll(account, message);
        assertEquals(2, receiver.downloads);
        assertTrue(local.attachments().stream().allMatch(a -> Files.isRegularFile(a.localPath())));
    }
}
