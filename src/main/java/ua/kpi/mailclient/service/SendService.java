package ua.kpi.mailclient.service;

import javafx.concurrent.Task;
import ua.kpi.mailclient.domain.Account;
import ua.kpi.mailclient.domain.Attachment;
import ua.kpi.mailclient.domain.EmailMessage;
import ua.kpi.mailclient.domain.InvalidMessageException;
import ua.kpi.mailclient.domain.MessageBuilder;
import ua.kpi.mailclient.domain.MessageState;
import ua.kpi.mailclient.mail.send.DraftOnFailureDecorator;
import ua.kpi.mailclient.mail.send.LoggingSenderDecorator;
import ua.kpi.mailclient.mail.send.MailSender;
import ua.kpi.mailclient.mail.send.MimeMessageFactory;
import ua.kpi.mailclient.mail.send.SendResult;
import ua.kpi.mailclient.mail.send.SmtpSender;
import ua.kpi.mailclient.storage.FolderRepository;
import ua.kpi.mailclient.storage.MessageRepository;

import java.nio.file.Files;
import java.time.Instant;
import java.util.function.Function;

public class SendService {
    private final MailSender sender;
    private final BackgroundExecutor executor;

    public SendService(MailSender sender, BackgroundExecutor executor) {
        this.sender = sender;
        this.executor = executor;
    }

    public static MailSender defaultChain(MessageRepository messages, FolderRepository folders,
                                          Function<Account, char[]> passwords) {
        return new LoggingSenderDecorator(
                new DraftOnFailureDecorator(
                        new SmtpSender(passwords), messages, folders));
    }

    public EmailMessage prepare(Account account, MessageBuilder builder) {
        EmailMessage m = builder
                .from(account.address())
                .sentAt(Instant.now())
                .state(MessageState.OUTBOX)
                .build();
        for (Attachment a : m.attachments()) {
            if (a.localPath() == null || !Files.isRegularFile(a.localPath())) {
                throw new InvalidMessageException("Файл вкладення «" + a.fileName() + "» не знайдено. Вилучіть його або додайте знову.");
            }
        }
        if (m.messageIdHeader() == null) {
            m = m.toBuilder().messageIdHeader(MimeMessageFactory.newMessageId(account.email())).build();
        }
        return m;
    }

    public Task<SendResult> send(Account account, EmailMessage prepared) {
        return executor.submit(() -> sendNow(account, prepared));
    }

    public SendResult sendNow(Account account, EmailMessage prepared) {
        return sender.send(prepared, account);
    }
}
