package ua.kpi.mailclient.service;

import javafx.concurrent.Task;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ua.kpi.mailclient.domain.Account;
import ua.kpi.mailclient.domain.EmailMessage;
import ua.kpi.mailclient.domain.Folder;
import ua.kpi.mailclient.domain.FolderType;
import ua.kpi.mailclient.domain.OperationType;
import ua.kpi.mailclient.domain.PendingOperation;
import ua.kpi.mailclient.domain.Protocol;
import ua.kpi.mailclient.domain.SortOrder;
import ua.kpi.mailclient.domain.SyncState;
import ua.kpi.mailclient.mail.MailException;
import ua.kpi.mailclient.mail.receive.ImapFolderClassifier;
import ua.kpi.mailclient.mail.receive.MailReceiverFactory;
import ua.kpi.mailclient.mail.receive.MessageBody;
import ua.kpi.mailclient.mail.receive.SyncResult;
import ua.kpi.mailclient.storage.FolderRepository;
import ua.kpi.mailclient.storage.MessageRepository;
import ua.kpi.mailclient.storage.PendingOperationRepository;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

public class SyncService {
    private static final Logger log = LoggerFactory.getLogger(SyncService.class);

    private final AccountService accounts;
    private final FolderRepository folders;
    private final MessageRepository messages;
    private final PendingOperationRepository pendingOperations;
    private final MailReceiverFactory receivers;
    private final BackgroundExecutor executor;
    private final AtomicBoolean syncing = new AtomicBoolean();
    private final Map<Long, ReentrantLock> accountLocks = new ConcurrentHashMap<>();

    public SyncService(AccountService accounts, FolderRepository folders, MessageRepository messages,
                       PendingOperationRepository pendingOperations, MailReceiverFactory receivers,
                       BackgroundExecutor executor) {
        this.accounts = accounts;
        this.folders = folders;
        this.messages = messages;
        this.pendingOperations = pendingOperations;
        this.receivers = receivers;
        this.executor = executor;
    }

    public Task<SyncResult> syncFolder(Account account, Folder folder) {
        return executor.submit(() -> synchronizeFolder(account, folder));
    }

    public Task<List<AccountSyncResult>> syncAll() {
        return executor.submit(this::synchronizeAll);
    }

    public Task<List<EmailMessage>> loadMessages(Folder folder, SortOrder order) {
        return executor.submit(() -> messages.findByFolder(folder.id(), order));
    }

    public Task<Map<Long, Integer>> loadUnreadCounts(List<Folder> list) {
        return executor.submit(() -> unreadCounts(list));
    }

    public Task<OpenedMessage> openMessage(Account account, EmailMessage message) {
        return executor.submit(() -> open(account, message));
    }

    public Task<EmailMessage> setRead(Account account, EmailMessage message, boolean read) {
        return executor.submit(() -> markRead(account, message, read));
    }

    public Task<List<EmailMessage>> setReadAll(Account account, List<EmailMessage> list, boolean read) {
        return executor.submit(() -> list.stream().map(m -> markRead(account, m, read)).toList());
    }

    public Task<Integer> moveMessages(Account account, List<EmailMessage> list, Folder target) {
        return executor.submit(() -> move(account, list, target));
    }

    public Task<Integer> deleteMessages(Account account, List<EmailMessage> list) {
        return executor.submit(() -> deletePermanently(account, list));
    }

    public Task<Integer> pushChangesAsync(Account account) {
        return executor.submit(() -> pushChanges(account));
    }

    public boolean isSyncing() {
        return syncing.get();
    }

    public List<AccountSyncResult> synchronizeAll() {
        if (!syncing.compareAndSet(false, true)) {
            return List.of();
        }
        try {
            List<AccountSyncResult> results = new ArrayList<>();
            for (Account account : accounts.findAll()) {
                results.add(synchronizeAccount(account));
            }
            return results;
        } finally {
            syncing.set(false);
        }
    }

    public AccountSyncResult synchronizeAccount(Account account) {
        ReentrantLock lock = lockFor(account);
        lock.lock();
        try {
            return synchronizeAccountLocked(account);
        } finally {
            lock.unlock();
        }
    }

    private ReentrantLock lockFor(Account account) {
        return accountLocks.computeIfAbsent(account.id(), id -> new ReentrantLock());
    }

    private AccountSyncResult synchronizeAccountLocked(Account account) {
        int added = 0;
        int postponed = 0;
        List<String> warnings = new ArrayList<>();
        try {
            updateFolders(account);
            for (Folder folder : folders.findByAccount(account.id())) {
                if (folder.isLocal()) {
                    continue;
                }
                try {
                    SyncResult r = synchronizeFolder(account, folder);
                    added += r.added();
                    postponed += r.postponed();
                } catch (MailException e) {
                    if (e.reason() != MailException.Reason.SERVER) {
                        throw e;
                    }
                    log.warn("Не вдалося синхронізувати папку {} ({})", folder.serverName(), account.email(), e);
                    warnings.add(folder.displayName() + ": " + e.getMessage());
                }
            }
            return new AccountSyncResult(account, added, postponed, warnings, null);
        } catch (MailException e) {
            log.warn("Синхронізацію {} перервано: {}", account.email(), e.getMessage());
            return new AccountSyncResult(account, added, postponed, warnings, e);
        }
    }

    public SyncResult synchronizeFolder(Account account, Folder folder) {
        if (folder.isLocal()) {
            return new SyncResult(folder, 0, 0, 0, 0);
        }
        return receivers.forAccount(account).synchronize(account, folder);
    }

    void updateFolders(Account account) {
        List<Folder> remote = receivers.forAccount(account).discoverFolders(account);
        if (remote.isEmpty()) {
            return;
        }
        Set<String> names = new HashSet<>();
        for (Folder f : remote) {
            folders.upsert(f);
            names.add(f.serverName());
        }
        for (Folder local : folders.findByAccount(account.id())) {
            // лишаємо INBOX, дублікати з іншим написанням видаляємо
            if (!local.isLocal() && !ImapFolderClassifier.INBOX.equals(local.serverName()) && !names.contains(local.serverName())) {
                log.info("Папку {} видалено на сервері, видаляємо локальну копію", local.serverName());
                folders.delete(local.id());
            }
        }
    }

    public OpenedMessage open(Account account, EmailMessage message) {
        EmailMessage full = messages.findById(message.id()).orElse(message);
        MailException bodyError = null;
        if (!full.isBodyLoaded()) {
            try {
                full = loadBody(account, full);
            } catch (MailException e) {
                bodyError = e;
            }
        }
        if (bodyError == null && !full.isRead()) {
            full = markRead(account, full, true);
        }
        return new OpenedMessage(full, bodyError);
    }

    public EmailMessage loadBody(Account account, EmailMessage message) {
        Folder folder = folders.findById(message.folderId())
                .orElseThrow(() -> new IllegalStateException("Папку листа не знайдено"));
        MessageBody body = receivers.forAccount(account).fetchBody(account, folder, message);
        messages.setBody(message.id(), body.text(), body.html());
        return message.withBody(body.text(), body.html());
    }

    public EmailMessage markRead(Account account, EmailMessage message, boolean read) {
        if (message.isRead() == read) {
            return message;
        }
        boolean onServer = account.incoming().protocol() == Protocol.IMAP && message.serverUid() != null;
        EmailMessage updated = message.toBuilder()
                .read(read)
                .syncState(onServer ? SyncState.PENDING : message.syncState())
                .restore();
        messages.updateFlags(updated);
        if (onServer) {
            pendingOperations.enqueue(PendingOperation.of(message.id(),
                    read ? OperationType.MARK_READ : OperationType.MARK_UNREAD, null));
        }
        return updated;
    }

    public Optional<Folder> trashFolder(Account account) {
        Optional<Folder> trash = folders.findByType(account.id(), FolderType.TRASH);
        if (account.incoming().protocol() == Protocol.IMAP) {
            return trash.filter(f -> !f.isLocal());
        }
        return trash;
    }

    public boolean canMoveTo(Account account, Folder target) {
        return target.accountId() == account.id()
                && (account.incoming().protocol() != Protocol.IMAP || !target.isLocal());
    }

    public int move(Account account, List<EmailMessage> list, Folder target) {
        if (!canMoveTo(account, target)) {
            throw new IllegalArgumentException("Лист не можна перемістити до папки «" + target.displayName() + "»");
        }
        boolean imap = account.incoming().protocol() == Protocol.IMAP;
        List<PendingOperation> queue = pendingOperations.findByAccount(account.id());
        int moved = 0;
        for (EmailMessage m : list) {
            if (m.folderId() == null || m.folderId() == target.id().longValue()) {
                continue;
            }
            Folder source = folders.findById(m.folderId()).orElse(null);
            if (source == null || source.accountId() != account.id()) {
                continue;
            }
            Optional<PendingOperation> previous = queue.stream()
                    .filter(op -> op.messageId() == m.id() && op.type() == OperationType.MOVE).findFirst();
            Optional<PendingOperation.MoveSource> onServer = previous.flatMap(PendingOperation::moveSource);
            if (onServer.isEmpty() && imap && m.serverUid() != null && !source.isLocal()) {
                onServer = Optional.of(new PendingOperation.MoveSource(source.id(), m.serverUid()));
            }
            previous.ifPresent(op -> pendingOperations.remove(op.id()));

            if (onServer.isEmpty()) {
                // POP3 або локальна чернетка
                messages.relocate(m.id(), target.id(), m.serverUid(), m.syncState());
            } else if (onServer.get().folderId() == target.id()) {
                // Лист повернули туди, де він лежить на сервері.
                messages.relocate(m.id(), target.id(), onServer.get().serverUid(), SyncState.SYNCED);
                messages.refreshSyncState(m.id());
            } else {
                // UID дійсний лише в старій папці
                messages.relocate(m.id(), target.id(), null, SyncState.PENDING);
                pendingOperations.enqueue(PendingOperation.move(m.id(), onServer.get()));
            }
            moved++;
        }
        return moved;
    }

    public int deletePermanently(Account account, List<EmailMessage> list) {
        ReentrantLock lock = lockFor(account);
        lock.lock();
        try {
            if (list.stream().anyMatch(m -> m.serverUid() == null && m.syncState() == SyncState.PENDING)) {
                // спершу завершуємо переміщення
                receivers.forAccount(account).pushPending(account);
            }
            Map<Long, List<EmailMessage>> byFolder = new java.util.LinkedHashMap<>();
            for (EmailMessage m : list) {
                messages.findById(m.id()).ifPresent(current ->
                        byFolder.computeIfAbsent(current.folderId(), k -> new ArrayList<>()).add(current));
            }
            int deleted = 0;
            for (Map.Entry<Long, List<EmailMessage>> e : byFolder.entrySet()) {
                Folder folder = folders.findById(e.getKey()).orElse(null);
                if (folder == null) {
                    continue;
                }
                List<String> uids = e.getValue().stream().map(EmailMessage::serverUid).filter(java.util.Objects::nonNull).toList();
                if (!uids.isEmpty()) {
                    receivers.forAccount(account).deletePermanently(account, folder, uids);
                }
                messages.deleteAll(e.getValue().stream().map(EmailMessage::id).toList());
                deleted += e.getValue().size();
            }
            return deleted;
        } finally {
            lock.unlock();
        }
    }

    public int pushChanges(Account account) {
        if (account.incoming().protocol() != Protocol.IMAP) {
            return 0;
        }
        ReentrantLock lock = lockFor(account);
        lock.lock();
        try {
            return receivers.forAccount(account).pushPending(account);
        } finally {
            lock.unlock();
        }
    }

    public Map<Long, Integer> unreadCounts(List<Folder> list) {
        return list.stream().collect(Collectors.toMap(Folder::id, f -> messages.countUnread(f.id())));
    }
}
