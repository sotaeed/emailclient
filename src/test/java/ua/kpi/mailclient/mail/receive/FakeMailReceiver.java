package ua.kpi.mailclient.mail.receive;

import jakarta.mail.MessagingException;
import ua.kpi.mailclient.domain.Account;
import ua.kpi.mailclient.domain.Address;
import ua.kpi.mailclient.domain.Attachment;
import ua.kpi.mailclient.domain.EmailMessage;
import ua.kpi.mailclient.domain.Folder;
import ua.kpi.mailclient.domain.MessageBuilder;
import ua.kpi.mailclient.domain.MessageState;
import ua.kpi.mailclient.domain.PendingOperation;
import ua.kpi.mailclient.mail.MailException;
import ua.kpi.mailclient.storage.FolderRepository;
import ua.kpi.mailclient.storage.MessageRepository;
import ua.kpi.mailclient.storage.PendingOperationRepository;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public class FakeMailReceiver extends MailReceiver {
    public final Map<String, LinkedHashMap<String, String>> server = new HashMap<>();
    public final List<Folder> remoteFolders = new ArrayList<>();
    public final Set<String> failingFolders = new HashSet<>();
    public MessagingException connectFailure;
    public MailException bodyFailure;
    public String body = "Текст листа";
    public boolean confirmOperations = true;
    public boolean mirror = true;
    public boolean accountWide;
    public final Map<String, String> messageIds = new HashMap<>();
    public final List<String> deletedUids = new ArrayList<>();
    public MailException deleteFailure;
    public RuntimeException listFailure;

    public Path downloadDir;
    public int downloads;

    public List<String> lastFetched = List.of();
    public List<PendingOperation> lastPushed = List.of();
    public int opened;
    public int closed;

    public FakeMailReceiver(MessageRepository messages, FolderRepository folders, PendingOperationRepository pending) {
        super(messages, folders, pending, account -> "secret".toCharArray());
    }

    public void put(String folder, String uid, String subject) {
        server.computeIfAbsent(folder, k -> new LinkedHashMap<>()).put(uid, subject);
    }

    public void remove(String folder, String uid) {
        server.get(folder).remove(uid);
    }

    @Override
    protected void openStore(Account account) throws MessagingException {
        opened++;
        if (connectFailure != null) {
            throw connectFailure;
        }
    }

    @Override
    protected Set<String> listRemoteIds(Folder folder) throws MessagingException {
        if (listFailure != null) {
            throw listFailure;
        }
        if (failingFolders.contains(folder.serverName())) {
            throw new MessagingException("NO [NONEXISTENT] Unknown Mailbox");
        }
        return new LinkedHashSet<>(server.getOrDefault(folder.serverName(), new LinkedHashMap<>()).keySet());
    }

    @Override
    protected List<EmailMessage> fetchMessages(Folder folder, List<String> ids) {
        lastFetched = List.copyOf(ids);
        Map<String, String> box = server.get(folder.serverName());
        return ids.stream().map(uid -> new MessageBuilder()
                .folderId(folder.id())
                .serverUid(uid)
                .from(Address.of("sender@ukr.net"))
                .to(Address.of("me@gmail.com"))
                .subject(box.get(uid))
                .messageIdHeader(messageIds.get(uid))
                .sentAt(Instant.ofEpochSecond(1_700_000_000L + Long.parseLong(uid)))
                .state(MessageState.RECEIVED)
                .bodyLoaded(false)
                .restore()).toList();
    }

    @Override
    protected Set<Long> pushPendingOperations(List<PendingOperation> operations) {
        lastPushed = List.copyOf(operations);
        return confirmOperations ? operations.stream().map(PendingOperation::id).collect(Collectors.toSet()) : Set.of();
    }

    @Override
    protected boolean mirrorsServerDeletions() {
        return mirror;
    }

    @Override
    protected boolean accountWideIds() {
        return accountWide;
    }

    @Override
    public void deletePermanently(Account account, Folder folder, List<String> serverUids) {
        if (deleteFailure != null) {
            throw deleteFailure;
        }
        deletedUids.addAll(serverUids);
    }

    @Override
    protected void closeStore() {
        closed++;
    }

    @Override
    public List<Folder> discoverFolders(Account account) {
        if (remoteFolders.isEmpty()) {
            return List.of();
        }
        return connected(account, () -> List.copyOf(remoteFolders));
    }

    @Override
    public Path downloadAttachment(Account account, Folder folder, EmailMessage message, Attachment attachment) {
        if (attachment.localPath() != null) {
            return attachment.localPath();
        }
        downloads++;
        try {
            Path file = downloadDir.resolve(downloads + "-" + attachment.fileName());
            Files.writeString(file, "вміст " + attachment.fileName());
            return file;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public MessageBody fetchBody(Account account, Folder folder, EmailMessage message) {
        if (bodyFailure != null) {
            throw bodyFailure;
        }
        return new MessageBody(body, null);
    }
}
