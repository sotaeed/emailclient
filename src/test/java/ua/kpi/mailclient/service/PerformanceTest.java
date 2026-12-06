package ua.kpi.mailclient.service;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import ua.kpi.mailclient.autoconfig.ConnectionTester;
import ua.kpi.mailclient.autoconfig.ProviderRegistry;
import ua.kpi.mailclient.domain.Account;
import ua.kpi.mailclient.domain.Address;
import ua.kpi.mailclient.domain.Attachment;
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
import ua.kpi.mailclient.domain.search.SearchExpression;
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

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PerformanceTest {
    private static final int MESSAGES = 1000;
    private static final int OPENS = 200;
    private static final long LIMIT_MS = 2000;

    private static Database db;
    private static BackgroundExecutor executor;
    private static SyncService sync;
    private static MessageRepository messages;
    private static Account account;
    private static Folder inbox;
    private static final StringBuilder report = new StringBuilder();

    @BeforeAll
    static void seed() {
        db = TestDatabase.open();
        TestDatabase.clear();
        AccountRepository accounts = new AccountRepository(db);
        FolderRepository folders = new FolderRepository(db);
        messages = new MessageRepository(db);
        PendingOperationRepository pending = new PendingOperationRepository(db);
        executor = new BackgroundExecutor();
        AccountService accountService = new AccountService(accounts, folders, new ProviderRegistry(db),
                new ConnectionTester(), new InMemoryCredentialStore());
        FakeMailReceiver receiver = new FakeMailReceiver(messages, folders, pending);
        MailReceiverFactory factory = new MailReceiverFactory(messages, folders, pending,
                new AttachmentFileStore(Path.of("unused")), a -> "secret".toCharArray()) {
            @Override
            public MailReceiver forAccount(Account a) {
                return receiver;
            }
        };
        sync = new SyncService(accountService, folders, messages, pending, factory, executor);
        account = accounts.save(new Account(null, null, "me@gmail.com", "Я",
                new ServerSettings(Protocol.IMAP, "imap.gmail.com", 993),
                new ServerSettings(Protocol.SMTP, "smtp.gmail.com", 465), "EmailClient:me@gmail.com"));
        inbox = folders.upsert(new Folder(null, account.id(), "INBOX", "Вхідні", FolderType.INBOX, null));

        Random random = new Random(42);
        String paragraph = "Добрий день! Надсилаю матеріали до звіту за грудень. Прошу переглянути розділи 2 і 3 "
                + "та повідомити про зауваження до п'ятниці. Hello, this is a mixed Ukrainian and English text. ";
        List<EmailMessage> batch = new ArrayList<>();
        String[] senders = {"ivan@ukr.net", "olena@gmail.com", "news@shop.ua", "dekanat@kpi.ua", "petro@i.ua"};
        for (int i = 1; i <= MESSAGES; i++) {
            String text = paragraph.repeat(10 + random.nextInt(30));
            MessageBuilder b = new MessageBuilder()
                    .folderId(inbox.id())
                    .serverUid(Integer.toString(i))
                    .from(new Address(senders[i % senders.length], "Відправник " + (i % senders.length)))
                    .to(account.address())
                    .subject((i % 7 == 0 ? "Звіт " : "Лист ") + i)
                    .textBody(text)
                    .htmlBody("<html><body><p>" + text.replace(". ", ".</p><p>") + "</p></body></html>")
                    .bodyLoaded(true)
                    .read(random.nextBoolean())
                    .importance(i % 11 == 0 ? Importance.HIGH : Importance.NORMAL)
                    .sentAt(Instant.ofEpochSecond(1_700_000_000L + i * 600L))
                    .state(MessageState.RECEIVED);
            if (i % 10 == 0) {
                b.attachment(new Attachment(null, "звіт-" + i + ".pdf", "application/pdf", 250_000, "1", (Path) null));
            }
            batch.add(b.restore());
        }
        assertEquals(MESSAGES, messages.insertAllIfAbsent(batch));
        environment();
    }

    @AfterAll
    static void printReport() {
        executor.close();
        TestDatabase.close();
        System.out.println(report);
    }

    private static void environment() {
        Runtime rt = Runtime.getRuntime();
        report.append("\n================ Вимірювання продуктивності (").append(MESSAGES).append(" листів у сховищі) ================\n")
                .append("ОС: ").append(System.getProperty("os.name")).append(' ').append(System.getProperty("os.version"))
                .append(" (").append(System.getProperty("os.arch")).append(")\n")
                .append("Java: ").append(System.getProperty("java.version")).append(", логічних процесорів: ")
                .append(rt.availableProcessors()).append(", пам'ять JVM: до ").append(rt.maxMemory() / (1024 * 1024)).append(" МБ\n");
    }

    private static double[] measure(int runs, Runnable action) {
        action.run(); // «прогрівання» JIT і кешу SQLite
        double[] ms = new double[runs];
        for (int i = 0; i < runs; i++) {
            long start = System.nanoTime();
            action.run();
            ms[i] = (System.nanoTime() - start) / 1_000_000.0;
        }
        Arrays.sort(ms);
        return ms;
    }

    private static void line(String operation, double[] ms) {
        double median = ms[ms.length / 2];
        double p95 = ms[(int) Math.ceil(ms.length * 0.95) - 1];
        double max = ms[ms.length - 1];
        report.append(String.format("%-58s медіана %7.1f мс, 95%% %7.1f мс, макс. %7.1f мс%n", operation, median, p95, max));
    }

    @Test
    void openingStoredMessageTakesLessThanTwoSeconds() {
        List<EmailMessage> list = messages.findByFolder(inbox.id(), SortOrder.DATE_DESC);
        Random random = new Random(7);
        double[] ms = measure(OPENS, () -> {
            EmailMessage m = list.get(random.nextInt(list.size()));
            assertTrue(sync.open(account, m).message().isBodyLoaded());
        });
        line("Відкриття листа з локальної бази (" + OPENS + " випадкових)", ms);
        assertTrue(ms[ms.length - 1] < LIMIT_MS, "відкриття листа триває довше 2 с");
    }

    @Test
    void folderListAndSearchAreFast() {
        double[] list = measure(10, () -> assertEquals(MESSAGES, messages.findByFolder(inbox.id(), SortOrder.DATE_DESC).size()));
        line("Завантаження списку папки (" + MESSAGES + " листів)", list);

        SearchExpression query = QueryParser.parse("звіт OR (from:ivan has:attachment)");
        double[] db = measure(10, () -> messages.searchInFolder(inbox.id(), query, SortOrder.DATE_DESC));
        line("Пошук у базі «звіт OR (from:ivan has:attachment)»", db);

        List<EmailMessage> loaded = messages.findByFolder(inbox.id(), SortOrder.DATE_DESC);
        Supplier<Long> filter = () -> loaded.stream().filter(query::matches).count();
        double[] memory = measure(20, filter::get);
        line("Миттєвий фільтр списку тим самим запитом (matches)", memory);

        assertEquals(filter.get().intValue(), messages.searchInFolder(inbox.id(), query, SortOrder.DATE_DESC).size(),
                "пошук у базі й фільтр у пам'яті дають однаковий результат");
        assertTrue(list[list.length - 1] < LIMIT_MS);
        assertTrue(db[db.length - 1] < LIMIT_MS);
    }
}
