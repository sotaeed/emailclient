package ua.kpi.mailclient.mail.receive;

import jakarta.mail.FetchProfile;
import jakarta.mail.Flags;
import jakarta.mail.FolderClosedException;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.StoreClosedException;
import jakarta.mail.UIDFolder;
import org.eclipse.angus.mail.pop3.POP3Folder;
import org.eclipse.angus.mail.pop3.POP3Store;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ua.kpi.mailclient.domain.Account;
import ua.kpi.mailclient.domain.EmailMessage;
import ua.kpi.mailclient.domain.Folder;
import ua.kpi.mailclient.domain.FolderType;
import ua.kpi.mailclient.domain.MessageState;
import ua.kpi.mailclient.domain.Protocol;
import ua.kpi.mailclient.mail.MailSessions;
import ua.kpi.mailclient.storage.AttachmentFileStore;
import ua.kpi.mailclient.storage.FolderRepository;
import ua.kpi.mailclient.storage.MessageRepository;
import ua.kpi.mailclient.storage.PendingOperationRepository;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

public class Pop3Receiver extends MailReceiver {
    private static final Logger log = LoggerFactory.getLogger(Pop3Receiver.class);

    private final AttachmentFileStore files;
    private POP3Store store;
    private Account account;
    private POP3Folder inbox;
    private final Map<String, Message> byUid = new HashMap<>();

    public Pop3Receiver(MessageRepository messages, FolderRepository folders, PendingOperationRepository pendingOperations,
                        Function<Account, char[]> passwords, AttachmentFileStore files) {
        super(messages, folders, pendingOperations, passwords);
        this.files = files;
    }

    @Override
    protected void openStore(Account account) throws MessagingException {
        this.account = account;
        Session session = MailSessions.create(account.incoming());
        store = (POP3Store) session.getStore(MailSessions.secureProtocol(Protocol.POP3));
        connect(store, account);
    }

    @Override
    protected Set<String> listRemoteIds(Folder folder) throws MessagingException {
        inbox = (POP3Folder) store.getFolder("INBOX");
        inbox.open(jakarta.mail.Folder.READ_ONLY);
        Message[] all = inbox.getMessages();
        FetchProfile profile = new FetchProfile();
        profile.add(UIDFolder.FetchProfileItem.UID);
        inbox.fetch(all, profile);

        Set<String> ids = new LinkedHashSet<>();
        byUid.clear();
        for (Message m : all) {
            String uid = inbox.getUID(m);
            if (uid != null) {
                ids.add(uid);
                byUid.put(uid, m);
            }
        }
        return ids;
    }

    @Override
    protected List<EmailMessage> fetchMessages(Folder folder, List<String> ids) throws MessagingException, IOException {
        List<EmailMessage> result = new ArrayList<>(ids.size());
        for (String uid : ids) {
            Message m = byUid.get(uid);
            if (m == null) {
                continue;
            }
            try {
                EmailMessage parsed = parser.parseFull(m, folder.id(), uid,
                        (name, data) -> files.save(folder.id(), uid, name, data));
                result.add(isSentByOwner(account, parsed) ? asSent(parsed) : parsed);
            } catch (FolderClosedException | StoreClosedException e) {
                throw e;
            } catch (Exception e) {
                log.warn("Не вдалося розібрати лист UIDL {}", uid, e);
            }
        }
        return result;
    }

    static boolean isSentByOwner(Account account, EmailMessage m) {
        if (account == null || m.from() == null || !m.from().email().equalsIgnoreCase(account.email())) {
            return false;
        }
        return m.to().stream().noneMatch(a -> a.email().equalsIgnoreCase(account.email()))
                && m.cc().stream().noneMatch(a -> a.email().equalsIgnoreCase(account.email()));
    }

    private EmailMessage asSent(EmailMessage m) {
        Folder sent = folders.ensureFolder(account.id(), FolderType.SENT);
        return m.toBuilder().folderId(sent.id()).state(MessageState.SENT).read(true).restore();
    }

    @Override
    protected boolean mirrorsServerDeletions() {
        return false;
    }

    @Override
    public void deletePermanently(Account account, Folder folder, List<String> serverUids) {
        if (serverUids.isEmpty()) {
            return;
        }
        connected(account, () -> {
            inbox = (POP3Folder) store.getFolder("INBOX");
            inbox.open(jakarta.mail.Folder.READ_WRITE);
            Message[] all = inbox.getMessages();
            FetchProfile profile = new FetchProfile();
            profile.add(UIDFolder.FetchProfileItem.UID);
            inbox.fetch(all, profile);
            Set<String> wanted = new HashSet<>(serverUids);
            for (Message m : all) {
                if (wanted.contains(inbox.getUID(m))) {
                    m.setFlag(Flags.Flag.DELETED, true);
                }
            }
            inbox.close(true);
            inbox = null;
            return null;
        });
    }

    @Override
    protected boolean accountWideIds() {
        return true;
    }

    @Override
    protected void closeStore() throws MessagingException {
        try {
            if (inbox != null && inbox.isOpen()) {
                inbox.close(false);
            }
        } finally {
            inbox = null;
            byUid.clear();
            account = null;
            if (store != null) {
                store.close();
            }
        }
    }
}
