package ua.kpi.mailclient;

import ua.kpi.mailclient.autoconfig.ConnectionTester;
import ua.kpi.mailclient.autoconfig.ProviderRegistry;
import ua.kpi.mailclient.mail.receive.MailReceiverFactory;
import ua.kpi.mailclient.security.CredentialStore;
import ua.kpi.mailclient.security.WindowsCredentialStore;
import ua.kpi.mailclient.service.AccountService;
import ua.kpi.mailclient.service.AttachmentService;
import ua.kpi.mailclient.service.CategoryService;
import ua.kpi.mailclient.service.DraftService;
import ua.kpi.mailclient.service.SearchService;
import ua.kpi.mailclient.service.SettingsService;
import ua.kpi.mailclient.service.SendService;
import ua.kpi.mailclient.service.BackgroundExecutor;
import ua.kpi.mailclient.service.SyncService;
import ua.kpi.mailclient.storage.AccountRepository;
import ua.kpi.mailclient.storage.AttachmentFileStore;
import ua.kpi.mailclient.storage.AttachmentRepository;
import ua.kpi.mailclient.storage.CategoryRepository;
import ua.kpi.mailclient.storage.Database;
import ua.kpi.mailclient.storage.FolderRepository;
import ua.kpi.mailclient.storage.MessageRepository;
import ua.kpi.mailclient.storage.PendingOperationRepository;
import ua.kpi.mailclient.storage.SettingsRepository;

/** Створює репозиторії та сервіси під час запуску. */
public final class AppContext implements AutoCloseable {
    private final Database database;
    private final AccountRepository accounts;
    private final FolderRepository folders;
    private final MessageRepository messages;
    private final AttachmentRepository attachments;
    private final CategoryRepository categories;
    private final PendingOperationRepository pendingOperations;
    private final AttachmentFileStore attachmentFiles;
    private final AccountService accountService;
    private final BackgroundExecutor executor;
    private final SyncService syncService;
    private final SendService sendService;
    private final DraftService draftService;
    private final AttachmentService attachmentService;
    private final CategoryService categoryService;
    private final SearchService searchService;
    private final SettingsService settingsService;

    private AppContext(Database database, CredentialStore credentials) {
        this.database = database;
        this.accounts = new AccountRepository(database);
        this.folders = new FolderRepository(database);
        this.messages = new MessageRepository(database);
        this.attachments = new AttachmentRepository(database);
        this.categories = new CategoryRepository(database);
        this.pendingOperations = new PendingOperationRepository(database);
        this.accountService = new AccountService(accounts, folders, new ProviderRegistry(database),
                new ConnectionTester(), credentials);
        this.attachmentFiles = new AttachmentFileStore(AppPaths.attachmentsDir());
        this.executor = new BackgroundExecutor();
        MailReceiverFactory receivers = new MailReceiverFactory(messages, folders, pendingOperations,
                attachmentFiles, accountService::password);
        this.syncService = new SyncService(accountService, folders, messages, pendingOperations, receivers, executor);
        this.sendService = new SendService(SendService.defaultChain(messages, folders, accountService::password), executor);
        this.draftService = new DraftService(messages, folders, executor);
        this.attachmentService = new AttachmentService(attachments, folders, receivers, executor);
        this.categoryService = new CategoryService(categories, messages, executor);
        this.searchService = new SearchService(messages, executor);
        this.settingsService = new SettingsService(new SettingsRepository(database));
    }

    public static AppContext create() {
        return new AppContext(Database.getInstance(), new WindowsCredentialStore());
    }

    public Database database() { return database; }
    public AccountRepository accounts() { return accounts; }
    public FolderRepository folders() { return folders; }
    public MessageRepository messages() { return messages; }
    public AttachmentRepository attachments() { return attachments; }
    public CategoryRepository categories() { return categories; }
    public PendingOperationRepository pendingOperations() { return pendingOperations; }
    public AccountService accountService() { return accountService; }
    public BackgroundExecutor executor() { return executor; }
    public SyncService syncService() { return syncService; }
    public SendService sendService() { return sendService; }
    public DraftService draftService() { return draftService; }
    public AttachmentService attachmentService() { return attachmentService; }
    public CategoryService categoryService() { return categoryService; }
    public SearchService searchService() { return searchService; }
    public SettingsService settingsService() { return settingsService; }
    public AttachmentFileStore attachmentFiles() { return attachmentFiles; }

    @Override
    public void close() {
        executor.close();
        database.close();
    }
}
