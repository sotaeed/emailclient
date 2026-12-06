package ua.kpi.mailclient.mail.receive;

import jakarta.mail.FetchProfile;
import jakarta.mail.Flags;
import jakarta.mail.FolderClosedException;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.StoreClosedException;
import jakarta.mail.UIDFolder;
import org.eclipse.angus.mail.imap.AppendUID;
import org.eclipse.angus.mail.imap.IMAPFolder;
import org.eclipse.angus.mail.imap.IMAPStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ua.kpi.mailclient.domain.Account;
import ua.kpi.mailclient.domain.Attachment;
import ua.kpi.mailclient.domain.EmailMessage;
import ua.kpi.mailclient.domain.Folder;
import ua.kpi.mailclient.domain.FolderType;
import ua.kpi.mailclient.domain.OperationType;
import ua.kpi.mailclient.domain.PendingOperation;
import ua.kpi.mailclient.domain.Protocol;
import ua.kpi.mailclient.mail.MailException;
import ua.kpi.mailclient.mail.MailSessions;
import ua.kpi.mailclient.storage.AttachmentFileStore;
import ua.kpi.mailclient.storage.FolderRepository;
import ua.kpi.mailclient.storage.MessageRepository;
import ua.kpi.mailclient.storage.PendingOperationRepository;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

public class ImapReceiver extends MailReceiver {
    private static final Logger log = LoggerFactory.getLogger(ImapReceiver.class);

    private final AttachmentFileStore files;
    private IMAPStore store;
    private IMAPFolder openFolder;

    public ImapReceiver(MessageRepository messages, FolderRepository folders, PendingOperationRepository pendingOperations,
                        Function<Account, char[]> passwords, AttachmentFileStore files) {
        super(messages, folders, pendingOperations, passwords);
        this.files = files;
    }

    @Override
    protected void openStore(Account account) throws MessagingException {
        Session session = MailSessions.create(account.incoming());
        store = (IMAPStore) session.getStore(MailSessions.secureProtocol(Protocol.IMAP));
        connect(store, account);
    }

    @Override
    protected Set<String> listRemoteIds(Folder folder) throws MessagingException {
        IMAPFolder f = open(folder);
        long validity = f.getUIDValidity();
        if (folder.uidValidity() == null || folder.uidValidity() != validity) {
            if (folder.uidValidity() != null) {
                int removed = messages.deleteServerCopies(folder.id());
                log.warn("Змінився UIDVALIDITY папки {}: видалено {} локальних копій для повторного завантаження",
                        folder.serverName(), removed);
            }
            folders.updateUidValidity(folder.id(), validity);
        }
        Set<String> ids = new LinkedHashSet<>();
        if (f.getMessageCount() == 0) {
            return ids;
        }
        for (Message m : f.getMessagesByUID(1, UIDFolder.LASTUID)) {
            if (m != null) {
                ids.add(Long.toString(f.getUID(m)));
            }
        }
        return ids;
    }

    @Override
    protected List<EmailMessage> fetchMessages(Folder folder, List<String> ids) throws MessagingException {
        if (ids.isEmpty()) {
            return List.of();
        }
        long[] uids = ids.stream().mapToLong(Long::parseLong).toArray();
        Message[] found = Arrays.stream(openFolder.getMessagesByUID(uids)).filter(Objects::nonNull).toArray(Message[]::new);

        FetchProfile profile = new FetchProfile();
        profile.add(FetchProfile.Item.ENVELOPE);
        profile.add(FetchProfile.Item.FLAGS);
        profile.add(FetchProfile.Item.CONTENT_INFO);
        profile.add(UIDFolder.FetchProfileItem.UID);
        for (String header : MimeMessageParser.EXTRA_HEADERS) {
            profile.add(header);
        }
        openFolder.fetch(found, profile);

        List<EmailMessage> result = new ArrayList<>(found.length);
        for (Message m : found) {
            long uid = openFolder.getUID(m);
            try {
                result.add(parser.parseHeaders(m, folder.id(), Long.toString(uid)));
            } catch (FolderClosedException | StoreClosedException e) {
                throw e;
            } catch (Exception e) {
                // пропускаємо пошкоджений лист
                log.warn("Не вдалося розібрати лист UID {} у папці {}", uid, folder.serverName(), e);
            }
        }
        return result;
    }

    @Override
    protected Set<Long> pushPendingOperations(List<PendingOperation> operations) throws MessagingException {
        Set<Long> confirmed = new HashSet<>();
        Map<Long, IMAPFolder> opened = new HashMap<>();
        try {
            for (PendingOperation op : operations) {
                try {
                    switch (op.type()) {
                        case MARK_READ, MARK_UNREAD -> setSeen(op, operations, opened);
                        case MOVE -> move(op, opened);
                        case DELETE -> {
                        }
                    }
                    confirmed.add(op.id());
                } catch (FolderClosedException | StoreClosedException e) {
                    throw e;
                } catch (MessagingException e) {
                    if (MailException.from("", e).isNetworkProblem()) {
                        throw e;
                    }
                    log.warn("Сервер не виконав операцію {} для листа {}", op.type(), op.messageId(), e);
                } catch (RuntimeException e) {
                    log.error("Помилка під час виконання операції {} для листа {}", op.type(), op.messageId(), e);
                }
            }
        } finally {
            for (IMAPFolder f : opened.values()) {
                closeQuietly(f);
            }
        }
        return confirmed;
    }

    @Override
    protected void closeStore() throws MessagingException {
        try {
            closeQuietly(openFolder);
            openFolder = null;
        } finally {
            if (store != null) {
                store.close();
            }
        }
    }

    @Override
    public List<Folder> discoverFolders(Account account) {
        return connected(account, () -> {
            List<ImapFolderClassifier.RemoteFolder> remote = new ArrayList<>();
            for (jakarta.mail.Folder f : store.getDefaultFolder().list("*")) {
                if (f instanceof IMAPFolder imap) {
                    remote.add(new ImapFolderClassifier.RemoteFolder(imap.getFullName(), imap.getSeparator(),
                            Set.of(imap.getAttributes())));
                }
            }
            return ImapFolderClassifier.classify(account.id(), remote);
        });
    }

    @Override
    public MessageBody fetchBody(Account account, Folder folder, EmailMessage message) {
        return connected(account, () -> {
            IMAPFolder f = open(folder);
            long uid = parseUid(message.serverUid());
            Message m = uid < 0 ? null : f.getMessageByUID(uid);
            if (m == null) {
                throw new MailException(MailException.Reason.SERVER,
                        "Лист не знайдено на сервері: можливо, його видалено або переміщено в іншу папку");
            }
            return parser.extractBody(m);
        });
    }

    @Override
    public Path downloadAttachment(Account account, Folder folder, EmailMessage message, Attachment attachment) {
        if (attachment.localPath() != null && Files.isRegularFile(attachment.localPath())) {
            return attachment.localPath();
        }
        return connected(account, () -> {
            IMAPFolder f = open(folder);
            long uid = parseUid(message.serverUid());
            Message m = uid < 0 ? null : f.getMessageByUID(uid);
            if (m == null) {
                throw new MailException(MailException.Reason.SERVER,
                        "Лист не знайдено на сервері: можливо, його видалено або переміщено в іншу папку");
            }
            Part part = MimeMessageParser.findPart(m, attachment.partRef());
            try (InputStream in = part.getInputStream()) {
                return files.save(folder.id(), message.serverUid(), attachment.fileName(), in);
            }
        });
    }

    private IMAPFolder open(Folder folder) throws MessagingException {
        closeQuietly(openFolder);
        IMAPFolder f = (IMAPFolder) store.getFolder(folder.serverName());
        f.open(jakarta.mail.Folder.READ_ONLY);
        openFolder = f;
        return f;
    }

    private record ServerLocation(Folder folder, long uid) {
    }

    private Optional<ServerLocation> locate(EmailMessage m, List<PendingOperation> operations) {
        if (m.serverUid() != null) {
            long uid = parseUid(m.serverUid());
            return folders.findById(m.folderId()).filter(f -> !f.isLocal() && uid >= 0).map(f -> new ServerLocation(f, uid));
        }
        for (PendingOperation op : operations) {
            if (op.messageId() == m.id() && op.moveSource().isPresent()) {
                PendingOperation.MoveSource src = op.moveSource().get();
                long uid = parseUid(src.serverUid());
                return folders.findById(src.folderId()).filter(f -> !f.isLocal() && uid >= 0).map(f -> new ServerLocation(f, uid));
            }
        }
        return Optional.empty();
    }

    private IMAPFolder openWritable(Folder folder, Map<Long, IMAPFolder> opened) throws MessagingException {
        IMAPFolder f = opened.get(folder.id());
        if (f == null) {
            f = (IMAPFolder) store.getFolder(folder.serverName());
            f.open(jakarta.mail.Folder.READ_WRITE);
            opened.put(folder.id(), f);
        }
        return f;
    }

    private void setSeen(PendingOperation op, List<PendingOperation> operations, Map<Long, IMAPFolder> opened)
            throws MessagingException {
        Optional<EmailMessage> message = messages.findById(op.messageId());
        if (message.isEmpty()) {
            return;
        }
        Optional<ServerLocation> location = locate(message.get(), operations);
        if (location.isEmpty()) {
            return;
        }
        Message m = openWritable(location.get().folder(), opened).getMessageByUID(location.get().uid());
        if (m != null) {
            m.setFlag(Flags.Flag.SEEN, op.type() == OperationType.MARK_READ);
        }
    }

    private void move(PendingOperation op, Map<Long, IMAPFolder> opened) throws MessagingException {
        Optional<PendingOperation.MoveSource> source = op.moveSource();
        Optional<EmailMessage> message = messages.findById(op.messageId());
        if (source.isEmpty() || message.isEmpty()) {
            return;
        }
        Optional<Folder> from = folders.findById(source.get().folderId());
        Optional<Folder> to = folders.findById(message.get().folderId());
        if (from.isEmpty() || to.isEmpty() || from.get().isLocal() || to.get().isLocal()) {
            return;
        }
        if (from.get().id().equals(to.get().id())) {
            messages.assignServerUid(message.get().id(), source.get().serverUid());
            return;
        }
        long uid = parseUid(source.get().serverUid());
        IMAPFolder f = openWritable(from.get(), opened);
        Message m = uid < 0 ? null : f.getMessageByUID(uid);
        if (m == null) {
            return; // лист уже видалено або переміщено на сервері
        }
        IMAPFolder target = (IMAPFolder) store.getFolder(to.get().serverName());
        AppendUID[] result = transfer(f, new Message[]{m}, target);
        if (result != null && result.length > 0 && result[0] != null) {
            if (!messages.assignServerUid(message.get().id(), Long.toString(result[0].uid))) {
                // лист уже завантажено в нову папку
                messages.delete(message.get().id());
            }
        }
    }

    private AppendUID[] transfer(IMAPFolder from, Message[] msgs, IMAPFolder target) throws MessagingException {
        if (store.hasCapability("MOVE")) {
            try {
                return from.moveUIDMessages(msgs, target);
            } catch (NullPointerException e) {
                // Angus Mail падає з NPE, якщо сервер не повернув COPYUID (ukr.net)
                log.debug("Сервер не повідомив новий UID після MOVE", e);
                return null;
            }
        }
        AppendUID[] uids = null;
        if (store.hasCapability("UIDPLUS")) {
            try {
                uids = from.copyUIDMessages(msgs, target);
            } catch (NullPointerException e) {
                log.debug("Сервер не повідомив новий UID після COPY", e);
            }
        } else {
            from.copyMessages(msgs, target);
        }
        from.setFlags(msgs, new Flags(Flags.Flag.DELETED), true);
        expunge(from, msgs);
        return uids;
    }

    private void expunge(IMAPFolder folder, Message[] msgs) throws MessagingException {
        if (store.hasCapability("UIDPLUS")) {
            folder.expunge(msgs);
        } else {
            folder.expunge();
        }
    }

    @Override
    public void deletePermanently(Account account, Folder folder, List<String> serverUids) {
        if (serverUids.isEmpty() || folder.isLocal()) {
            return;
        }
        connected(account, () -> {
            IMAPFolder f = (IMAPFolder) store.getFolder(folder.serverName());
            f.open(jakarta.mail.Folder.READ_WRITE);
            openFolder = f;
            long[] uids = serverUids.stream().mapToLong(ImapReceiver::parseUid).filter(u -> u >= 0).toArray();
            Message[] msgs = Arrays.stream(f.getMessagesByUID(uids)).filter(Objects::nonNull).toArray(Message[]::new);
            if (msgs.length == 0) {
                return null;
            }
            Optional<Folder> trash = folders.findByType(account.id(), FolderType.TRASH)
                    .filter(t -> !t.isLocal() && !t.id().equals(folder.id()));
            if (trash.isPresent() && isGmail(account)) {
                IMAPFolder trashFolder = (IMAPFolder) store.getFolder(trash.get().serverName());
                AppendUID[] moved = transfer(f, msgs, trashFolder);
                if (moved != null) {
                    long[] trashUids = Arrays.stream(moved).filter(Objects::nonNull).mapToLong(a -> a.uid).toArray();
                    trashFolder.open(jakarta.mail.Folder.READ_WRITE);
                    try {
                        Message[] inTrash = Arrays.stream(trashFolder.getMessagesByUID(trashUids))
                                .filter(Objects::nonNull).toArray(Message[]::new);
                        trashFolder.setFlags(inTrash, new Flags(Flags.Flag.DELETED), true);
                        expunge(trashFolder, inTrash);
                    } finally {
                        closeQuietly(trashFolder);
                    }
                }
                return null;
            }
            f.setFlags(msgs, new Flags(Flags.Flag.DELETED), true);
            expunge(f, msgs);
            return null;
        });
    }

    private static boolean isGmail(Account account) {
        String host = account.incoming().host().toLowerCase(java.util.Locale.ROOT);
        return host.endsWith("gmail.com") || host.endsWith("googlemail.com");
    }

    private static long parseUid(String serverUid) {
        try {
            return serverUid == null ? -1 : Long.parseLong(serverUid);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static void closeQuietly(jakarta.mail.Folder f) {
        if (f != null && f.isOpen()) {
            try {
                f.close(false);
            } catch (MessagingException | RuntimeException e) {
                log.debug("Помилка під час закриття папки {}", f.getFullName(), e);
            }
        }
    }
}
