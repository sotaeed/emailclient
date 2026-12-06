package ua.kpi.mailclient.mail.receive;

import jakarta.mail.MessagingException;
import jakarta.mail.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ua.kpi.mailclient.domain.Account;
import ua.kpi.mailclient.domain.Attachment;
import ua.kpi.mailclient.domain.EmailMessage;
import ua.kpi.mailclient.domain.Folder;
import ua.kpi.mailclient.domain.PendingOperation;
import ua.kpi.mailclient.mail.MailException;
import ua.kpi.mailclient.storage.FolderRepository;
import ua.kpi.mailclient.storage.MessageRepository;
import ua.kpi.mailclient.storage.PendingOperationRepository;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/** Базовий клас отримання пошти. synchronize() – шаблонний метод, кроки реалізують підкласи. */
public abstract class MailReceiver {
    private static final Logger log = LoggerFactory.getLogger(MailReceiver.class);

    public static final int MAX_NEW_PER_SYNC = 500;

    public static final int MAX_ATTEMPTS = 5;

    protected final MessageRepository messages;
    protected final FolderRepository folders;
    protected final PendingOperationRepository pendingOperations;
    protected final MimeMessageParser parser = new MimeMessageParser();
    private final Function<Account, char[]> passwords;

    protected MailReceiver(MessageRepository messages, FolderRepository folders,
                           PendingOperationRepository pendingOperations, Function<Account, char[]> passwords) {
        this.messages = messages;
        this.folders = folders;
        this.pendingOperations = pendingOperations;
        this.passwords = passwords;
    }

    public final SyncResult synchronize(Account account, Folder folder) {
        return connected(account, () -> {
            int pushed = applyPendingOperations(account);
            Set<String> remote = listRemoteIds(folder);
            Set<String> local = accountWideIds()
                    ? messages.findServerUidsByAccount(folder.accountId())
                    : messages.findServerUids(folder.id());

            List<String> fresh = new ArrayList<>();
            for (String id : remote) {
                if (!local.contains(id)) {
                    fresh.add(id);
                }
            }
            int postponed = Math.max(0, fresh.size() - MAX_NEW_PER_SYNC);
            if (postponed > 0) {
                // спершу найновіші
                fresh = new ArrayList<>(fresh.subList(postponed, fresh.size()));
            }
            int added = saveNew(fetchMessages(folder, fresh));

            int removed = 0;
            if (mirrorsServerDeletions()) {
                Set<String> missing = new HashSet<>(local);
                missing.removeAll(remote);
                removed = messages.deleteByServerUids(folder.id(), missing);
            }
            log.info("Синхронізовано папку {} ({}): нових {}, видалено {}, змін передано {}, відкладено {}",
                    folder.serverName(), account.email(), added, removed, pushed, postponed);
            return new SyncResult(folder, added, removed, pushed, postponed);
        });
    }

    // кроки алгоритму, які реалізують підкласи
    protected abstract void openStore(Account account) throws MessagingException;

    protected abstract Set<String> listRemoteIds(Folder folder) throws MessagingException, IOException;

    protected abstract List<EmailMessage> fetchMessages(Folder folder, List<String> ids) throws MessagingException, IOException;

    protected abstract void closeStore() throws MessagingException;

    // гачки зі стандартною поведінкою, підкласи перевизначають їх за потреби
    protected Set<Long> pushPendingOperations(List<PendingOperation> operations) throws MessagingException {
        return Set.of();
    }

    protected boolean mirrorsServerDeletions() {
        return true;
    }

    protected boolean accountWideIds() {
        return false;
    }

    public final int pushPending(Account account) {
        if (pendingOperations.findByAccount(account.id()).isEmpty()) {
            return 0;
        }
        return connected(account, () -> applyPendingOperations(account));
    }

    public void deletePermanently(Account account, Folder folder, List<String> serverUids) {
    }

    public List<Folder> discoverFolders(Account account) {
        return List.of();
    }

    public MessageBody fetchBody(Account account, Folder folder, EmailMessage message) {
        return new MessageBody(message.textBody(), message.htmlBody());
    }

    public Path downloadAttachment(Account account, Folder folder, EmailMessage message, Attachment attachment) {
        if (attachment.localPath() != null) {
            return attachment.localPath();
        }
        throw new MailException(MailException.Reason.SERVER,
                "Вкладення «" + attachment.fileName() + "» недоступне: його немає на комп'ютері, а сервер не дозволяє завантажити його окремо");
    }

    @FunctionalInterface
    protected interface StoreWork<T> {
        T run() throws MessagingException, IOException;
    }

    protected final <T> T connected(Account account, StoreWork<T> work) {
        String host = account.incoming().host();
        try {
            openStore(account);
            return work.run();
        } catch (MessagingException | IOException e) {
            throw MailException.from(host, e);
        } catch (MailException e) {
            throw e;
        } catch (RuntimeException e) {
            // щоб помилка зупиняла лише цю папку
            log.error("Неочікувана помилка під час роботи із сервером {}", host, e);
            throw new MailException(MailException.Reason.SERVER,
                    "Неочікувана помилка під час обміну даними із сервером " + host + " (подробиці в журналі)", e);
        } finally {
            try {
                closeStore();
            } catch (MessagingException | RuntimeException e) {
                log.debug("Помилка під час закриття з'єднання з {}", host, e);
            }
        }
    }

    protected final void connect(Service store, Account account) throws MessagingException {
        char[] password = passwords.apply(account);
        try {
            store.connect(account.incoming().host(), account.incoming().port(), account.email(), new String(password));
        } finally {
            Arrays.fill(password, '\0');
        }
    }

    private int saveNew(List<EmailMessage> fetched) {
        return messages.insertAllIfAbsent(fetched);
    }

    private int applyPendingOperations(Account account) throws MessagingException {
        List<PendingOperation> ops = pendingOperations.findByAccount(account.id());
        if (ops.isEmpty()) {
            return 0;
        }
        Set<Long> confirmed = pushPendingOperations(ops);
        Set<Long> touched = new LinkedHashSet<>();
        for (PendingOperation op : ops) {
            if (confirmed.contains(op.id())) {
                pendingOperations.remove(op.id());
            } else if (op.attempts() + 1 >= MAX_ATTEMPTS) {
                // забагато спроб – відмовляємося від операції
                log.warn("Операцію {} для листа {} скасовано після {} невдалих спроб", op.type(), op.messageId(), MAX_ATTEMPTS);
                pendingOperations.remove(op.id());
            } else {
                pendingOperations.incrementAttempts(op.id());
            }
            touched.add(op.messageId());
        }
        touched.forEach(messages::refreshSyncState);
        return confirmed.size();
    }
}
