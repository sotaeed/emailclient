package ua.kpi.mailclient.service;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ua.kpi.mailclient.domain.Account;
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
import ua.kpi.mailclient.storage.AccountRepository;
import ua.kpi.mailclient.storage.CategoryRepository;
import ua.kpi.mailclient.storage.Database;
import ua.kpi.mailclient.storage.FolderRepository;
import ua.kpi.mailclient.storage.MessageRepository;
import ua.kpi.mailclient.storage.TestDatabase;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CategoryServiceTest {
    private static Database db;
    private final AccountRepository accounts = new AccountRepository(db);
    private final FolderRepository folders = new FolderRepository(db);
    private final MessageRepository messages = new MessageRepository(db);

    private BackgroundExecutor executor;
    private CategoryService service;
    private Account account;
    private List<EmailMessage> inbox;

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
        service = new CategoryService(new CategoryRepository(db), messages, executor);
        account = accounts.save(new Account(null, null, "me@gmail.com", "",
                new ServerSettings(Protocol.IMAP, "imap.gmail.com", 993),
                new ServerSettings(Protocol.SMTP, "smtp.gmail.com", 465), "EmailClient:me@gmail.com"));
        Folder folder = folders.upsert(new Folder(null, account.id(), "INBOX", "Вхідні", FolderType.INBOX, null));
        for (String uid : List.of("1", "2")) {
            messages.insertIfAbsent(new MessageBuilder().folderId(folder.id()).serverUid(uid).subject("Лист " + uid)
                    .state(MessageState.RECEIVED).restore());
        }
        inbox = messages.findByFolder(folder.id(), SortOrder.DATE_DESC);
    }

    @AfterEach
    void stop() {
        executor.close();
    }

    private Category create(String name, String color) {
        return service.save(new Category(null, account.id(), name, color));
    }

    @Test
    void categoriesAreCreatedRenamedAndKeptUnique() {
        Category work = create("Робота", "#1a73e8");
        create("Навчання", "#0b8043");
        assertThrows(IllegalArgumentException.class, () -> create("робота", "#000000"));

        Category renamed = service.save(new Category(work.id(), account.id(), "Проєкт", "#d93025"));
        assertEquals("Проєкт", renamed.name());
        List<Category> list = service.categories(account);
        assertEquals(2, list.size());
        assertTrue(list.stream().anyMatch(k -> k.name().equals("Проєкт") && k.color().equals("#d93025")));
    }

    @Test
    void severalCategoriesCanBeAssignedToSeveralMessages() {
        Category work = create("Робота", "#1a73e8");
        Category study = create("Навчання", "#0b8043");
        service.assign(inbox, work, true);
        service.assign(List.of(inbox.get(0)), study, true);

        assertEquals(2, messages.findById(inbox.get(0).id()).orElseThrow().categories().size());
        assertEquals(1, messages.findById(inbox.get(1).id()).orElseThrow().categories().size());

        service.assign(inbox, work, false);
        assertEquals(List.of("Навчання"), messages.findById(inbox.get(0).id()).orElseThrow()
                .categories().stream().map(Category::name).toList());
        assertTrue(messages.findById(inbox.get(1).id()).orElseThrow().categories().isEmpty());
    }

    @Test
    void deletedCategoryDisappearsFromMessages() {
        Category work = create("Робота", "#1a73e8");
        service.assign(inbox, work, true);
        service.delete(work);
        assertTrue(service.categories(account).isEmpty());
        assertTrue(messages.findById(inbox.get(0).id()).orElseThrow().categories().isEmpty());
    }

    @Test
    void importanceIsChangedLocally() {
        service.changeImportance(inbox, Importance.HIGH);
        assertEquals(Importance.HIGH, messages.findById(inbox.get(0).id()).orElseThrow().importance());
        assertEquals(Importance.HIGH, messages.findById(inbox.get(1).id()).orElseThrow().importance());
    }

    @Test
    void quotesAreNotAllowedInCategoryNames() {
        assertThrows(IllegalArgumentException.class, () -> create("Робота \"терміново\"", "#000000"));
        assertEquals("Мої справи", create("Мої справи", "#000000").name());
    }
}
