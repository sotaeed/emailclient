package ua.kpi.mailclient.mail.send;

import jakarta.mail.Message;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import ua.kpi.mailclient.domain.Address;
import ua.kpi.mailclient.domain.Attachment;
import ua.kpi.mailclient.domain.EmailMessage;
import ua.kpi.mailclient.domain.Importance;
import ua.kpi.mailclient.domain.MessageBuilder;
import ua.kpi.mailclient.domain.MessageState;
import ua.kpi.mailclient.mail.MailSessions;
import ua.kpi.mailclient.mail.receive.MimeMessageParser;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Comparator;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MimeMessageFactoryTest {
    private static Path dir;
    private static Path pdf;
    private static final byte[] PDF = "%PDF-1.4 звіт".getBytes(StandardCharsets.UTF_8);
    private static final Instant SENT = Instant.parse("2026-12-04T08:30:00Z");

    private final Session session = Session.getInstance(new Properties());
    private final MimeMessageFactory factory = new MimeMessageFactory();

    @BeforeAll
    static void prepare() throws IOException {
        // Такі самі глобальні параметри MIME, як у програмі (назви вкладень за RFC 2047).
        MailSessions.configureMime();
        dir = Files.createTempDirectory("mime-factory-test");
        pdf = dir.resolve("report.pdf");
        Files.write(pdf, PDF);
    }

    @AfterAll
    static void cleanUp() throws IOException {
        try (var files = Files.walk(dir)) {
            files.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        }
    }

    private EmailMessage sample() {
        return new MessageBuilder()
                .from(new Address("me@gmail.com", "Іван Музиченко"))
                .to(new Address("olena@ukr.net", "Олена Петренко"))
                .cc(Address.of("boss@i.ua"))
                .bcc(Address.of("secret@gmail.com"))
                .subject("Звіт за грудень")
                .textBody("Добрий день!\nЗвіт у вкладенні.")
                .importance(Importance.HIGH)
                .inReplyTo("<prev@ukr.net>")
                .messageIdHeader("<test-1@gmail.com>")
                .sentAt(SENT)
                .attachment(new Attachment(null, "звіт.pdf", "application/pdf", PDF.length, null, pdf))
                .state(MessageState.OUTBOX)
                .build();
    }

    private static MimeMessage reparse(Session session, MimeMessage mime) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        mime.writeTo(out, new String[]{"Bcc", "Content-Length"});
        return new MimeMessage(session, new ByteArrayInputStream(out.toByteArray()));
    }

    @Test
    void messageSurvivesRoundTripThroughMime() throws Exception {
        MimeMessage mime = factory.create(session, sample());
        assertEquals("<test-1@gmail.com>", mime.getMessageID());
        assertEquals(3, mime.getAllRecipients().length, "прихована копія входить до одержувачів SMTP");

        Path saved = dir.resolve("parsed");
        Files.createDirectories(saved);
        EmailMessage back = new MimeMessageParser().parseFull(reparse(session, mime), 1, "1",
                (name, data) -> {
                    Path f = saved.resolve("attachment.bin");
                    Files.copy(data, f);
                    return f;
                });

        assertEquals("Звіт за грудень", back.subject());
        assertEquals("Іван Музиченко", back.from().name());
        assertEquals("olena@ukr.net", back.to().get(0).email());
        assertEquals("Олена Петренко", back.to().get(0).name());
        assertEquals("boss@i.ua", back.cc().get(0).email());
        assertTrue(back.bcc().isEmpty(), "одержувачі прихованої копії не потрапляють до листа, який бачать інші");
        assertEquals(Importance.HIGH, back.importance());
        assertEquals("<prev@ukr.net>", back.inReplyTo());
        assertEquals("<test-1@gmail.com>", back.messageIdHeader());
        assertEquals(SENT, back.sentAt());
        assertEquals("Добрий день!\nЗвіт у вкладенні.", back.textBody().replace("\r\n", "\n").strip());
        assertEquals(1, back.attachments().size());
        assertEquals("звіт.pdf", back.attachments().get(0).fileName());
        assertEquals("application/pdf", back.attachments().get(0).mimeType());
        assertArrayEquals(PDF, Files.readAllBytes(back.attachments().get(0).localPath()));
    }

    @Test
    void plainMessageWithoutAttachmentsIsSinglePart() throws Exception {
        EmailMessage m = new MessageBuilder().from(Address.of("me@gmail.com")).to(Address.of("a@ukr.net"))
                .subject("Привіт").textBody("Текст").importance(Importance.LOW).state(MessageState.OUTBOX).build();
        MimeMessage mime = factory.create(session, m);
        assertTrue(mime.isMimeType("text/plain"));
        assertEquals("5 (Lowest)", mime.getHeader("X-Priority")[0]);
        assertEquals(1, mime.getRecipients(Message.RecipientType.TO).length);
        assertTrue(mime.getMessageID() != null, "Message-ID створюється автоматично");
    }

    @Test
    void missingAttachmentFileIsReported() {
        EmailMessage m = sample().toBuilder()
                .attachments(java.util.List.of(new Attachment(null, "нема.txt", "text/plain", 1, null, dir.resolve("нема.txt"))))
                .build();
        IOException e = assertThrows(IOException.class, () -> factory.create(session, m));
        assertTrue(e.getMessage().contains("нема.txt"));
    }

    @Test
    void messageIdUsesSenderDomain() {
        String id = MimeMessageFactory.newMessageId("Me@Gmail.com");
        assertTrue(id.startsWith("<") && id.endsWith("@gmail.com>"));
        assertTrue(!id.equals(MimeMessageFactory.newMessageId("me@gmail.com")));
    }
}
