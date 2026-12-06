package ua.kpi.mailclient.service;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ua.kpi.mailclient.autoconfig.ConnectionProblem;
import ua.kpi.mailclient.autoconfig.ConnectionResult;
import ua.kpi.mailclient.autoconfig.ConnectionTester;
import ua.kpi.mailclient.autoconfig.ProviderRegistry;
import ua.kpi.mailclient.domain.Account;
import ua.kpi.mailclient.domain.Folder;
import ua.kpi.mailclient.domain.FolderType;
import ua.kpi.mailclient.domain.Protocol;
import ua.kpi.mailclient.domain.ServerSettings;
import ua.kpi.mailclient.security.InMemoryCredentialStore;
import ua.kpi.mailclient.storage.AccountRepository;
import ua.kpi.mailclient.storage.Database;
import ua.kpi.mailclient.storage.FolderRepository;
import ua.kpi.mailclient.storage.TestDatabase;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AccountServiceTest {
    private static Database db;

    private final InMemoryCredentialStore credentials = new InMemoryCredentialStore();
    private final FakeTester tester = new FakeTester();
    private final FolderRepository folders = new FolderRepository(db);
    private final AccountService service = new AccountService(new AccountRepository(db), folders,
            new ProviderRegistry(db), tester, credentials);

    static class FakeTester extends ConnectionTester {
        ConnectionResult incomingResult = ConnectionResult.ok("ok");
        ConnectionResult outgoingResult = ConnectionResult.ok("ok");
        int calls;

        @Override
        public ConnectionResult test(ServerSettings server, String username, char[] password) {
            calls++;
            return server.protocol() == Protocol.SMTP ? outgoingResult : incomingResult;
        }
    }

    @BeforeAll
    static void open() {
        db = TestDatabase.open();
    }

    @AfterAll
    static void close() {
        TestDatabase.close();
    }

    @BeforeEach
    void clean() {
        TestDatabase.clear();
    }

    @Test
    void gmailUsesImap() {
        Account a = service.autoConfigure("student@gmail.com").orElseThrow();
        assertEquals(new ServerSettings(Protocol.IMAP, "imap.gmail.com", 993), a.incoming());
        assertEquals(new ServerSettings(Protocol.SMTP, "smtp.gmail.com", 465), a.outgoing());
    }

    @Test
    void iuaUsesPop3() {
        Account a = service.autoConfigure("student@I.UA").orElseThrow();
        assertEquals(Protocol.POP3, a.incoming().protocol());
    }

    @Test
    void unknownProviderIsNotConfigured() {
        assertTrue(service.autoConfigure("student@example.com").isEmpty());
    }

    @Test
    void passwordIsStoredOnlyInCredentialStore() {
        Account saved = service.addAccount(service.autoConfigure("student@ukr.net").orElseThrow(), "секрет".toCharArray());
        assertTrue(credentials.contains(saved.credentialKey()));
        assertEquals("секрет", new String(service.password(saved)));
        String dbDump = db.read(c -> {
            try (var st = c.createStatement(); var rs = st.executeQuery("SELECT * FROM account")) {
                StringBuilder sb = new StringBuilder();
                while (rs.next()) {
                    for (int i = 1; i <= rs.getMetaData().getColumnCount(); i++) {
                        sb.append(rs.getString(i)).append('|');
                    }
                }
                return sb.toString();
            }
        });
        assertFalse(dbDump.contains("секрет"));
    }

    @Test
    void imapAccountGetsInboxOnly() {
        Account saved = service.addAccount(service.autoConfigure("student@gmail.com").orElseThrow(), "p".toCharArray());
        List<Folder> list = folders.findByAccount(saved.id());
        assertEquals(List.of(FolderType.INBOX), list.stream().map(Folder::type).toList());
    }

    @Test
    void pop3AccountGetsLocalFolders() {
        Account saved = service.addAccount(service.autoConfigure("student@i.ua").orElseThrow(), "p".toCharArray());
        List<FolderType> types = folders.findByAccount(saved.id()).stream().map(Folder::type).toList();
        assertEquals(List.of(FolderType.INBOX, FolderType.DRAFTS, FolderType.SENT, FolderType.TRASH), types);
    }

    @Test
    void duplicateAccountIsRejected() {
        service.addAccount(service.autoConfigure("student@gmail.com").orElseThrow(), "p".toCharArray());
        assertThrows(AccountException.class,
                () -> service.addAccount(service.autoConfigure("Student@Gmail.com").orElseThrow(), "p".toCharArray()));
    }

    @Test
    void removingAccountDeletesPassword() {
        Account saved = service.addAccount(service.autoConfigure("student@gmail.com").orElseThrow(), "p".toCharArray());
        service.removeAccount(saved);
        assertFalse(credentials.contains(saved.credentialKey()));
        assertTrue(service.findAll().isEmpty());
    }

    @Test
    void incomingFailureStopsCheck() {
        tester.incomingResult = ConnectionResult.failure(ConnectionProblem.AUTHENTICATION, "сервер відхилив пароль");
        ConnectionResult r = service.testConnection(service.autoConfigure("student@ukr.net").orElseThrow(), "p".toCharArray());
        assertFalse(r.success());
        assertTrue(r.message().startsWith("Сервер отримання пошти"));
        assertEquals(1, tester.calls);
    }

    @Test
    void gmailAuthFailureMentionsAppPassword() {
        tester.outgoingResult = ConnectionResult.failure(ConnectionProblem.AUTHENTICATION, "сервер відхилив пароль");
        ConnectionResult r = service.testConnection(service.autoConfigure("student@gmail.com").orElseThrow(), "p".toCharArray());
        assertTrue(r.message().contains("пароль застосунку"));
    }

    @Test
    void serverSettingsAndPasswordCanBeChanged() {
        Account a = service.addAccount(service.autoConfigure("student@ukr.net").orElseThrow(), "old".toCharArray());
        Account changed = new Account(a.id(), a.providerId(), a.email(), "Студент",
                new ServerSettings(Protocol.IMAP, "imap2.ukr.net", 993), a.outgoing(), a.credentialKey());

        service.updateAccount(changed, null);
        Account stored = service.findAll().get(0);
        assertEquals("imap2.ukr.net", stored.incoming().host());
        assertEquals("Студент", stored.displayName());
        assertEquals("old", new String(service.password(stored)), "порожній пароль залишає збережений");

        service.updateAccount(changed, "new".toCharArray());
        assertEquals("new", new String(service.password(stored)));
    }

    @Test
    void addressAndProtocolCannotBeChanged() {
        Account a = service.addAccount(service.autoConfigure("student@ukr.net").orElseThrow(), "pwd".toCharArray());
        Account otherProtocol = new Account(a.id(), a.providerId(), a.email(), "",
                new ServerSettings(Protocol.POP3, "pop3.ukr.net", 995), a.outgoing(), a.credentialKey());
        assertThrows(AccountException.class, () -> service.updateAccount(otherProtocol, null));
        Account otherEmail = new Account(a.id(), a.providerId(), "other@ukr.net", "", a.incoming(), a.outgoing(),
                a.credentialKey());
        assertThrows(AccountException.class, () -> service.updateAccount(otherEmail, null));
    }

    @Test
    void passwordIsNotWrittenToDatabaseFiles() throws java.io.IOException {
        String secret = "Sekretnyi-Parol-2026";
        service.addAccount(service.autoConfigure("student@gmail.com").orElseThrow(), secret.toCharArray());
        byte[] needle = secret.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        int checked = 0;
        try (var files = java.nio.file.Files.list(TestDatabase.home())) {
            for (java.nio.file.Path f : files.filter(p -> p.getFileName().toString().startsWith("mail.db")).toList()) {
                byte[] content = java.nio.file.Files.readAllBytes(f);
                assertFalse(contains(content, needle), "пароль знайдено у файлі " + f.getFileName());
                checked++;
            }
        }
        assertTrue(checked > 0);
        assertTrue(credentials.load(AccountService.credentialKeyFor("student@gmail.com")).isPresent());
    }

    private static boolean contains(byte[] haystack, byte[] needle) {
        outer:
        for (int i = 0; i <= haystack.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }
}
