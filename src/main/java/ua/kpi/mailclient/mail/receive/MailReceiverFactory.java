package ua.kpi.mailclient.mail.receive;

import ua.kpi.mailclient.domain.Account;
import ua.kpi.mailclient.storage.AttachmentFileStore;
import ua.kpi.mailclient.storage.FolderRepository;
import ua.kpi.mailclient.storage.MessageRepository;
import ua.kpi.mailclient.storage.PendingOperationRepository;

import java.util.function.Function;

public class MailReceiverFactory {
    private final MessageRepository messages;
    private final FolderRepository folders;
    private final PendingOperationRepository pendingOperations;
    private final AttachmentFileStore files;
    private final Function<Account, char[]> passwords;

    public MailReceiverFactory(MessageRepository messages, FolderRepository folders,
                               PendingOperationRepository pendingOperations, AttachmentFileStore files,
                               Function<Account, char[]> passwords) {
        this.messages = messages;
        this.folders = folders;
        this.pendingOperations = pendingOperations;
        this.files = files;
        this.passwords = passwords;
    }

    public MailReceiver forAccount(Account account) {
        return switch (account.incoming().protocol()) {
            case IMAP -> new ImapReceiver(messages, folders, pendingOperations, passwords, files);
            case POP3 -> new Pop3Receiver(messages, folders, pendingOperations, passwords, files);
            case SMTP -> throw new IllegalArgumentException("SMTP не використовується для отримання пошти");
        };
    }
}
