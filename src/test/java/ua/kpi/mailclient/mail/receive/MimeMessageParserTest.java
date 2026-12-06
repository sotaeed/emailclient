package ua.kpi.mailclient.mail.receive;

import jakarta.activation.DataHandler;
import jakarta.mail.Flags;
import jakarta.mail.Message;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import jakarta.mail.util.ByteArrayDataSource;
import org.junit.jupiter.api.Test;
import ua.kpi.mailclient.domain.Attachment;
import ua.kpi.mailclient.domain.EmailMessage;
import ua.kpi.mailclient.domain.Importance;
import ua.kpi.mailclient.domain.MessageState;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Comparator;
import java.util.Date;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MimeMessageParserTest {
    private static final Instant SENT = Instant.parse("2026-12-01T09:15:30Z");
    private static final byte[] PDF = "%PDF-1.4 тестовий файл".getBytes(StandardCharsets.UTF_8);

    private final Session session = Session.getInstance(new Properties());
    private final MimeMessageParser parser = new MimeMessageParser();

    private MimeMessage sample() throws Exception {
        MimeMessage msg = new MimeMessage(session);
        msg.setFrom(new InternetAddress("ivan@ukr.net", "Іван Петренко", "UTF-8"));
        msg.setRecipients(Message.RecipientType.TO, InternetAddress.parse("me@gmail.com, olena@gmail.com"));
        msg.setRecipients(Message.RecipientType.CC, InternetAddress.parse("boss@i.ua"));
        msg.setSubject("Звіт за грудень", "UTF-8");
        msg.setSentDate(Date.from(SENT));
        msg.setHeader("X-Priority", "1 (Highest)");
        msg.setHeader("In-Reply-To", "<prev@ukr.net>");

        MimeBodyPart text = new MimeBodyPart();
        text.setText("Привіт, звіт у вкладенні.", "UTF-8");
        MimeBodyPart html = new MimeBodyPart();
        html.setText("<p>Привіт, <b>звіт</b> у вкладенні.</p><img src=\"cid:logo\">", "UTF-8", "html");
        MimeMultipart alternative = new MimeMultipart("alternative");
        alternative.addBodyPart(text);
        alternative.addBodyPart(html);
        MimeBodyPart alternativePart = new MimeBodyPart();
        alternativePart.setContent(alternative);

        MimeBodyPart logo = new MimeBodyPart();
        logo.setDataHandler(new DataHandler(new ByteArrayDataSource(new byte[]{1, 2, 3}, "image/png")));
        logo.setContentID("<logo>");
        logo.setDisposition(Part.INLINE);
        MimeMultipart related = new MimeMultipart("related");
        related.addBodyPart(alternativePart);
        related.addBodyPart(logo);
        MimeBodyPart relatedPart = new MimeBodyPart();
        relatedPart.setContent(related);

        MimeBodyPart pdf = new MimeBodyPart();
        pdf.setDataHandler(new DataHandler(new ByteArrayDataSource(PDF, "application/pdf")));
        pdf.setFileName("звіт.pdf");
        pdf.setDisposition(Part.ATTACHMENT);

        MimeMultipart mixed = new MimeMultipart();
        mixed.addBodyPart(relatedPart);
        mixed.addBodyPart(pdf);
        msg.setContent(mixed);
        return roundTrip(msg);
    }

    private MimeMessage roundTrip(MimeMessage msg) throws Exception {
        msg.saveChanges();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        msg.writeTo(out);
        return new MimeMessage(session, new ByteArrayInputStream(out.toByteArray()));
    }

    private MimeMessage raw(String text) throws Exception {
        return new MimeMessage(session, new ByteArrayInputStream(text.replace("\n", "\r\n").getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void fullMessageIsParsedWithAttachmentSavedToFile() throws Exception {
        Path dir = Files.createTempDirectory("parser-test");
        try {
            EmailMessage m = parser.parseFull(sample(), 5, "UIDL-1",
                    (name, data) -> {
                        Path file = dir.resolve(name);
                        Files.copy(data, file);
                        return file;
                    });

            assertEquals(5L, (long) m.folderId());
            assertEquals("UIDL-1", m.serverUid());
            assertEquals(MessageState.RECEIVED, m.state());
            assertEquals("ivan@ukr.net", m.from().email());
            assertEquals("Іван Петренко", m.from().name());
            assertEquals(2, m.to().size());
            assertEquals("boss@i.ua", m.cc().get(0).email());
            assertEquals("Звіт за грудень", m.subject());
            assertEquals(SENT, m.sentAt());
            assertEquals(Importance.HIGH, m.importance());
            assertEquals("<prev@ukr.net>", m.inReplyTo());
            assertNotNull(m.messageIdHeader());
            assertFalse(m.isRead());
            assertTrue(m.isBodyLoaded());
            assertEquals("Привіт, звіт у вкладенні.", m.textBody().strip());
            assertTrue(m.htmlBody().contains("<b>звіт</b>"));

            assertEquals(1, m.attachments().size(), "вбудоване зображення не є вкладенням");
            Attachment a = m.attachments().get(0);
            assertEquals("звіт.pdf", a.fileName());
            assertEquals("application/pdf", a.mimeType());
            assertEquals("1", a.partRef());
            assertNotNull(a.localPath());
            assertArrayEquals(PDF, Files.readAllBytes(a.localPath()));
            assertEquals(PDF.length, a.size());
        } finally {
            try (var files = Files.walk(dir)) {
                files.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
    }

    @Test
    void headersOnlyDoNotReadTextButListAttachments() throws Exception {
        MimeMessage msg = sample();
        msg.setFlag(Flags.Flag.SEEN, true);
        EmailMessage m = parser.parseHeaders(msg, 5, "42");

        assertFalse(m.isBodyLoaded());
        assertNull(m.textBody());
        assertNull(m.htmlBody());
        assertTrue(m.isRead());
        assertEquals(1, m.attachments().size());
        assertNull(m.attachments().get(0).localPath());
        assertEquals("1", m.attachments().get(0).partRef());
    }

    @Test
    void bodyIsExtractedAndPartsAreFoundByReference() throws Exception {
        MimeMessage msg = sample();
        MessageBody body = parser.extractBody(msg);
        assertEquals("Привіт, звіт у вкладенні.", body.text().strip());
        assertTrue(body.html().contains("<b>звіт</b>"));

        assertEquals("звіт.pdf", MimeMessageParser.findPart(msg, "1").getFileName());
        assertTrue(MimeMessageParser.findPart(msg, "0.0.1").isMimeType("text/html"));
    }

    @Test
    void rfc2047FileNamesAreDecoded() throws Exception {
        MimeMessage msg = raw("""
                From: ivan@ukr.net
                To: me@gmail.com
                Subject: =?UTF-8?B?0JLQutC70LDQtNC10L3QvdGP?=
                MIME-Version: 1.0
                Content-Type: multipart/mixed; boundary="b1"

                --b1
                Content-Type: text/plain; charset=UTF-8

                Текст
                --b1
                Content-Type: application/pdf; name="=?UTF-8?B?0LfQstGW0YIucGRm?="
                Content-Disposition: attachment; filename="=?UTF-8?B?0LfQstGW0YIucGRm?="
                Content-Transfer-Encoding: base64

                JVBERi0xLjQ=
                --b1--
                """);
        EmailMessage m = parser.parseHeaders(msg, 1, "1");
        assertEquals("Вкладення", m.subject());
        assertEquals("звіт.pdf", m.attachments().get(0).fileName());
    }

    @Test
    void invalidRecipientsAreSkippedAndUnknownCharsetFallsBackToUtf8() throws Exception {
        MimeMessage msg = raw("""
                From: Відправник <sender@ukr.net>
                To: undisclosed-recipients:;
                Subject: test
                MIME-Version: 1.0
                Content-Type: text/plain; charset=x-unknown-charset
                Content-Transfer-Encoding: 8bit

                Текст листа
                """);
        EmailMessage m = parser.parseFull(msg, 1, "1", null);
        assertTrue(m.to().isEmpty());
        assertEquals("sender@ukr.net", m.from().email());
        assertEquals("Текст листа", m.textBody().strip());
        assertTrue(m.attachments().isEmpty());
    }

    @Test
    void importanceIsReadFromDifferentHeaders() throws Exception {
        assertEquals(Importance.LOW, MimeMessageParser.importance(raw("X-Priority: 5 (Lowest)\n\nx\n")));
        assertEquals(Importance.LOW, MimeMessageParser.importance(raw("Importance: low\n\nx\n")));
        assertEquals(Importance.HIGH, MimeMessageParser.importance(raw("Importance: High\n\nx\n")));
        assertEquals(Importance.HIGH, MimeMessageParser.importance(raw("Priority: urgent\n\nx\n")));
        assertEquals(Importance.NORMAL, MimeMessageParser.importance(raw("Subject: x\n\nx\n")));
    }

    @Test
    void inlineImagesAreEmbeddedIntoHtml() throws Exception {
        EmailMessage m = parser.parseFull(sample(), 1, "1", (name, data) -> Files.createTempFile("att", ".bin"));
        assertFalse(m.htmlBody().contains("cid:logo"));
        assertTrue(m.htmlBody().contains("src=\"data:image/png;base64,AQID\""));

        MessageBody body = parser.extractBody(sample());
        assertTrue(body.html().contains("data:image/png;base64,AQID"));
    }

    @Test
    void gmailPastedImageIsShownInTextAndKeptAsAttachment() throws Exception {
        MimeMessage msg = raw("""
                From: me@gmail.com
                To: me@ukr.net
                Subject: screenshot
                MIME-Version: 1.0
                Content-Type: multipart/mixed; boundary="m"

                --m
                Content-Type: multipart/alternative; boundary="a"

                --a
                Content-Type: text/plain; charset=UTF-8

                Привіт [image: image.png]
                --a
                Content-Type: text/html; charset=UTF-8

                <div>Привіт<img src="cid:ii_abc123" alt="image.png"></div>
                --a--
                --m
                Content-Type: image/png; name="image.png"
                Content-Disposition: attachment; filename="image.png"
                Content-Transfer-Encoding: base64
                Content-ID: <ii_abc123>
                X-Attachment-Id: ii_abc123

                AQID
                --m--
                """);
        EmailMessage m = parser.parseFull(msg, 1, "1", null);
        assertTrue(m.htmlBody().contains("src=\"data:image/png;base64,AQID\""));
        assertFalse(m.htmlBody().contains("cid:"));
        assertEquals(1, m.attachments().size());
        assertEquals("image.png", m.attachments().get(0).fileName());
    }
}
