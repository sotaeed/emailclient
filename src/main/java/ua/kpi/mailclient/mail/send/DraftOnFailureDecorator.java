package ua.kpi.mailclient.mail.send;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ua.kpi.mailclient.domain.Account;
import ua.kpi.mailclient.domain.EmailMessage;
import ua.kpi.mailclient.domain.Folder;
import ua.kpi.mailclient.domain.FolderType;
import ua.kpi.mailclient.domain.MessageState;
import ua.kpi.mailclient.domain.SyncState;
import ua.kpi.mailclient.storage.FolderRepository;
import ua.kpi.mailclient.storage.MessageRepository;

import java.time.Instant;

public class DraftOnFailureDecorator extends SenderDecorator {
    private static final Logger log = LoggerFactory.getLogger(DraftOnFailureDecorator.class);

    private final MessageRepository messages;
    private final FolderRepository folders;

    public DraftOnFailureDecorator(MailSender wrapped, MessageRepository messages, FolderRepository folders) {
        super(wrapped);
        this.messages = messages;
        this.folders = folders;
    }

    @Override
    public SendResult send(EmailMessage message, Account account) {
        SendResult result = super.send(message, account);
        try {
            return result.withStored(result.isAccepted() ? saveSent(message, account) : saveDraft(message, account));
        } catch (RuntimeException e) {
            // помилку збереження копії лише логуємо
            log.error("Не вдалося зберегти локальну копію листа після надсилання", e);
            return result;
        }
    }

    private EmailMessage saveSent(EmailMessage message, Account account) {
        Folder sent = folders.ensureFolder(account.id(), FolderType.SENT);
        return messages.saveLocal(message.toBuilder()
                .folderId(sent.id())
                .serverUid(null)
                .state(MessageState.SENT)
                .read(true)
                .bodyLoaded(true)
                .syncState(SyncState.SYNCED)
                .sentAt(message.sentAt() == null ? Instant.now() : message.sentAt())
                .restore());
    }

    private EmailMessage saveDraft(EmailMessage message, Account account) {
        Folder drafts = folders.ensureFolder(account.id(), FolderType.DRAFTS);
        return messages.saveLocal(message.toBuilder()
                .folderId(drafts.id())
                .serverUid(null)
                .state(MessageState.DRAFT)
                .read(true)
                .bodyLoaded(true)
                .syncState(SyncState.SYNCED)
                .restore());
    }
}
