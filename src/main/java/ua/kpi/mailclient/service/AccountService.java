package ua.kpi.mailclient.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ua.kpi.mailclient.autoconfig.ConnectionProblem;
import ua.kpi.mailclient.autoconfig.ConnectionResult;
import ua.kpi.mailclient.autoconfig.ConnectionTester;
import ua.kpi.mailclient.autoconfig.ProviderPreset;
import ua.kpi.mailclient.autoconfig.ProviderRegistry;
import ua.kpi.mailclient.domain.Account;
import ua.kpi.mailclient.domain.Folder;
import ua.kpi.mailclient.domain.FolderType;
import ua.kpi.mailclient.domain.Protocol;
import ua.kpi.mailclient.security.CredentialStore;
import ua.kpi.mailclient.storage.AccountRepository;
import ua.kpi.mailclient.storage.FolderRepository;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

public class AccountService {
    private static final Logger log = LoggerFactory.getLogger(AccountService.class);
    private static final String CREDENTIAL_PREFIX = "EmailClient:";

    public static final String LOCAL_FOLDER_PREFIX = Folder.LOCAL_PREFIX;

    private final AccountRepository accounts;
    private final FolderRepository folders;
    private final ProviderRegistry providers;
    private final ConnectionTester tester;
    private final CredentialStore credentials;

    public AccountService(AccountRepository accounts, FolderRepository folders, ProviderRegistry providers,
                          ConnectionTester tester, CredentialStore credentials) {
        this.accounts = accounts;
        this.folders = folders;
        this.providers = providers;
        this.tester = tester;
        this.credentials = credentials;
    }

    public static String credentialKeyFor(String email) {
        return CREDENTIAL_PREFIX + email.strip().toLowerCase(Locale.ROOT);
    }

    public List<Account> findAll() {
        return accounts.findAll();
    }

    public boolean exists(String email) {
        return accounts.findByEmail(email).isPresent();
    }

    public Optional<ProviderPreset> findPreset(String email) {
        return providers.findByEmail(email);
    }

    public Optional<Account> autoConfigure(String email) {
        return providers.findByEmail(email).map(p -> new Account(null, p.id(), email.strip(), "",
                p.preferredIncoming(), p.smtp(), credentialKeyFor(email)));
    }

    public ConnectionResult testConnection(Account account, char[] password) {
        ConnectionResult in = tester.test(account.incoming(), account.email(), password);
        if (!in.success()) {
            return withHint(account, in.withPrefix("Сервер отримання пошти: "));
        }
        ConnectionResult out = tester.test(account.outgoing(), account.email(), password);
        if (!out.success()) {
            return withHint(account, out.withPrefix("Сервер надсилання пошти: "));
        }
        return ConnectionResult.ok("Підключення до серверів отримання та надсилання пошти успішне");
    }

    private ConnectionResult withHint(Account account, ConnectionResult r) {
        if (r.problem() == ConnectionProblem.AUTHENTICATION
                && account.email().toLowerCase(Locale.ROOT).matches(".*@(gmail|googlemail)\\.com$")) {
            return new ConnectionResult(false, r.problem(), r.message()
                    + ". Для Gmail потрібен пароль застосунку (обліковий запис Google → Безпека → Паролі застосунків).");
        }
        return r;
    }

    public Account addAccount(Account account, char[] password) {
        if (exists(account.email())) {
            throw new AccountException("Обліковий запис " + account.email() + " уже додано");
        }
        credentials.save(account.credentialKey(), password);
        try {
            Account saved = accounts.save(account);
            createDefaultFolders(saved);
            log.info("Додано обліковий запис {} ({})", saved.email(), saved.incoming().protocol());
            return saved;
        } catch (RuntimeException e) {
            credentials.delete(account.credentialKey());
            throw e;
        }
    }

    private void createDefaultFolders(Account a) {
        folders.upsert(new Folder(null, a.id(), "INBOX", "Вхідні", FolderType.INBOX, null));
        if (a.incoming().protocol() == Protocol.POP3) {
            folders.upsert(new Folder(null, a.id(), LOCAL_FOLDER_PREFIX + "Drafts", "Чернетки", FolderType.DRAFTS, null));
            folders.upsert(new Folder(null, a.id(), LOCAL_FOLDER_PREFIX + "Sent", "Надіслані", FolderType.SENT, null));
            folders.upsert(new Folder(null, a.id(), LOCAL_FOLDER_PREFIX + "Trash", "Видалені", FolderType.TRASH, null));
        }
    }

    public Account updateAccount(Account account, char[] newPassword) {
        Account current = accounts.findById(account.id())
                .orElseThrow(() -> new AccountException("Обліковий запис не знайдено"));
        if (!current.email().equalsIgnoreCase(account.email())
                || current.incoming().protocol() != account.incoming().protocol()) {
            throw new AccountException("Адресу й протокол отримання пошти змінити не можна. Видаліть і додайте обліковий запис повторно.");
        }
        if (newPassword != null && newPassword.length > 0) {
            credentials.save(current.credentialKey(), newPassword);
        }
        Account saved = accounts.save(account);
        log.info("Змінено параметри облікового запису {}", saved.email());
        return saved;
    }

    public void removeAccount(Account account) {
        accounts.delete(account.id());
        credentials.delete(account.credentialKey());
        log.info("Видалено обліковий запис {}", account.email());
    }

    public char[] password(Account account) {
        return credentials.load(account.credentialKey()).orElseThrow(() -> new AccountException(
                "Пароль облікового запису " + account.email() + " не знайдено у сховищі ОС. Видаліть і додайте обліковий запис повторно."));
    }
}
