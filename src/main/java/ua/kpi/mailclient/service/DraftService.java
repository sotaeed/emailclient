package ua.kpi.mailclient.service;

import javafx.concurrent.Task;
import ua.kpi.mailclient.domain.Account;
import ua.kpi.mailclient.domain.EmailMessage;
import ua.kpi.mailclient.domain.Folder;
import ua.kpi.mailclient.domain.FolderType;
import ua.kpi.mailclient.domain.MessageBuilder;
import ua.kpi.mailclient.domain.SyncState;
import ua.kpi.mailclient.storage.FolderRepository;
import ua.kpi.mailclient.storage.MessageRepository;

import java.time.Instant;

public class DraftService {
    private final MessageRepository messages;
    private final FolderRepository folders;
    private final BackgroundExecutor executor;

    public DraftService(MessageRepository messages, FolderRepository folders, BackgroundExecutor executor) {
        this.messages = messages;
        this.folders = folders;
        this.executor = executor;
    }

    public Task<EmailMessage> saveDraft(Account account, MessageBuilder builder) {
        return executor.submit(() -> save(account, builder));
    }

    public EmailMessage save(Account account, MessageBuilder builder) {
        Folder drafts = folders.ensureFolder(account.id(), FolderType.DRAFTS);
        EmailMessage draft = builder
                .folderId(drafts.id())
                .from(account.address())
                .serverUid(null)
                .read(true)
                .bodyLoaded(true)
                .syncState(SyncState.SYNCED)
                .sentAt(Instant.now())
                .buildDraft();
        return messages.saveLocal(draft);
    }

    public MessageBuilder edit(EmailMessage draft) {
        MessageBuilder b = MessageBuilder.fromDraft(draft);
        if (draft.serverUid() != null) {
            b.id(null).serverUid(null);
        }
        return b;
    }

    public Task<EmailMessage> loadDraft(EmailMessage draft) {
        return executor.submit(() -> messages.findById(draft.id()).orElse(draft));
    }

    public void delete(EmailMessage draft) {
        if (draft.id() != null) {
            messages.delete(draft.id());
        }
    }
}
