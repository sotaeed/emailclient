package ua.kpi.mailclient.service;

import javafx.concurrent.Task;
import ua.kpi.mailclient.domain.Account;
import ua.kpi.mailclient.domain.Attachment;
import ua.kpi.mailclient.domain.EmailMessage;
import ua.kpi.mailclient.domain.Folder;
import ua.kpi.mailclient.mail.receive.MailReceiverFactory;
import ua.kpi.mailclient.storage.AttachmentRepository;
import ua.kpi.mailclient.storage.FolderRepository;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

public class AttachmentService {
    private final AttachmentRepository attachments;
    private final FolderRepository folders;
    private final MailReceiverFactory receivers;
    private final BackgroundExecutor executor;

    public AttachmentService(AttachmentRepository attachments, FolderRepository folders,
                             MailReceiverFactory receivers, BackgroundExecutor executor) {
        this.attachments = attachments;
        this.folders = folders;
        this.receivers = receivers;
        this.executor = executor;
    }

    public Task<Path> saveAs(Account account, EmailMessage message, Attachment attachment, Path target) {
        return executor.submit(() -> saveTo(account, message, attachment, target));
    }

    public Task<EmailMessage> downloadAllAsync(Account account, EmailMessage message) {
        return executor.submit(() -> downloadAll(account, message));
    }

    public Path saveTo(Account account, EmailMessage message, Attachment attachment, Path target) {
        Path source = ensureLocal(account, message, attachment);
        try {
            Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
            return target;
        } catch (IOException e) {
            throw new UncheckedIOException("Не вдалося зберегти файл " + target, e);
        }
    }

    public Path ensureLocal(Account account, EmailMessage message, Attachment attachment) {
        if (attachment.localPath() != null && Files.isRegularFile(attachment.localPath())) {
            return attachment.localPath();
        }
        Folder folder = folders.findById(message.folderId())
                .orElseThrow(() -> new IllegalStateException("Папку листа не знайдено"));
        Path path = receivers.forAccount(account).downloadAttachment(account, folder, message, attachment);
        if (attachment.id() != null) {
            attachments.updateLocalPath(attachment.id(), path);
        }
        return path;
    }

    public EmailMessage downloadAll(Account account, EmailMessage message) {
        List<Attachment> local = new ArrayList<>();
        for (Attachment a : message.attachments()) {
            local.add(a.withLocalPath(ensureLocal(account, message, a)));
        }
        return message.toBuilder().attachments(local).restore();
    }
}
