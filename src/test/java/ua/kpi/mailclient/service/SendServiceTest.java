package ua.kpi.mailclient.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import ua.kpi.mailclient.domain.Account;
import ua.kpi.mailclient.domain.Address;
import ua.kpi.mailclient.domain.Attachment;
import ua.kpi.mailclient.domain.EmailMessage;
import ua.kpi.mailclient.domain.InvalidMessageException;
import ua.kpi.mailclient.domain.MessageBuilder;
import ua.kpi.mailclient.domain.MessageState;
import ua.kpi.mailclient.domain.Protocol;
import ua.kpi.mailclient.domain.ServerSettings;
import ua.kpi.mailclient.mail.send.SendResult;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SendServiceTest {
    private final BackgroundExecutor executor = new BackgroundExecutor();
    private final SendResult accepted = SendResult.accepted("250 OK");
    private final SendService service = new SendService((message, account) -> accepted, executor);
    private final Account account = new Account(7L, null, "me@gmail.com", "Іван",
            new ServerSettings(Protocol.IMAP, "imap.gmail.com", 993),
            new ServerSettings(Protocol.SMTP, "smtp.gmail.com", 465), "EmailClient:me@gmail.com");

    @AfterEach
    void stop() {
        executor.close();
    }

    @Test
    void preparedMessageGetsSenderDateAndMessageId() {
        EmailMessage m = service.prepare(account, new MessageBuilder().to(Address.of("olena@ukr.net")).subject("Привіт"));
        assertEquals("me@gmail.com", m.from().email());
        assertEquals("Іван", m.from().name());
        assertEquals(MessageState.OUTBOX, m.state());
        assertNotNull(m.sentAt());
        assertTrue(m.messageIdHeader().endsWith("@gmail.com>"));
        assertSame(accepted, service.sendNow(account, m));
    }

    @Test
    void existingMessageIdIsKeptForRetries() {
        EmailMessage m = service.prepare(account, new MessageBuilder().to(Address.of("olena@ukr.net"))
                .messageIdHeader("<retry@gmail.com>"));
        assertEquals("<retry@gmail.com>", m.messageIdHeader());
    }

    @Test
    void messageWithoutRecipientsIsRejected() {
        InvalidMessageException e = assertThrows(InvalidMessageException.class,
                () -> service.prepare(account, new MessageBuilder().subject("Без адреси")));
        assertTrue(e.getMessage().contains("одержувача"));
    }

    @Test
    void missingAttachmentFileIsRejected() {
        MessageBuilder b = new MessageBuilder().to(Address.of("olena@ukr.net"))
                .attachment(new Attachment(null, "звіт.pdf", "application/pdf", 10, null, Path.of("немає", "звіт.pdf")));
        InvalidMessageException e = assertThrows(InvalidMessageException.class, () -> service.prepare(account, b));
        assertTrue(e.getMessage().contains("звіт.pdf"));
    }
}
