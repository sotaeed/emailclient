package ua.kpi.mailclient.mail.send;

import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import ua.kpi.mailclient.domain.Address;
import ua.kpi.mailclient.domain.Attachment;
import ua.kpi.mailclient.domain.EmailMessage;
import ua.kpi.mailclient.domain.Importance;

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.nio.file.Files;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public class MimeMessageFactory {
    private static final String CHARSET = "UTF-8";

    public static String newMessageId(String fromEmail) {
        String domain = fromEmail == null || !fromEmail.contains("@") ? "localhost"
                : fromEmail.substring(fromEmail.indexOf('@') + 1).toLowerCase(Locale.ROOT);
        return "<" + UUID.randomUUID() + "@" + domain + ">";
    }

    public MimeMessage create(Session session, EmailMessage m) throws MessagingException, IOException {
        String messageId = m.messageIdHeader();
        MimeMessage mime = new MimeMessage(session) {
            @Override
            protected void updateMessageID() throws MessagingException {
                // за Message-ID потім знайдемо копію в «Надісланих»
                if (messageId != null) {
                    setHeader("Message-ID", messageId);
                } else {
                    super.updateMessageID();
                }
            }
        };
        if (m.from() != null) {
            mime.setFrom(internet(m.from()));
        }
        mime.setRecipients(Message.RecipientType.TO, internet(m.to()));
        mime.setRecipients(Message.RecipientType.CC, internet(m.cc()));
        mime.setRecipients(Message.RecipientType.BCC, internet(m.bcc()));
        mime.setSubject(m.subject(), CHARSET);
        mime.setSentDate(m.sentAt() == null ? new Date() : Date.from(m.sentAt()));
        if (m.inReplyTo() != null && !m.inReplyTo().isBlank()) {
            mime.setHeader("In-Reply-To", m.inReplyTo());
            mime.setHeader("References", m.inReplyTo());
        }
        if (m.importance() == Importance.HIGH) {
            mime.setHeader("X-Priority", "1 (Highest)");
            mime.setHeader("Importance", "High");
        } else if (m.importance() == Importance.LOW) {
            mime.setHeader("X-Priority", "5 (Lowest)");
            mime.setHeader("Importance", "Low");
        }

        String text = m.textBody() == null ? "" : m.textBody();
        if (m.attachments().isEmpty()) {
            if (m.htmlBody() == null) {
                mime.setText(text, CHARSET);
            } else {
                mime.setContent(alternative(text, m.htmlBody()));
            }
        } else {
            MimeMultipart mixed = new MimeMultipart();
            MimeBodyPart body = new MimeBodyPart();
            if (m.htmlBody() == null) {
                body.setText(text, CHARSET);
            } else {
                body.setContent(alternative(text, m.htmlBody()));
            }
            mixed.addBodyPart(body);
            for (Attachment a : m.attachments()) {
                mixed.addBodyPart(attachment(a));
            }
            mime.setContent(mixed);
        }
        mime.saveChanges();
        return mime;
    }

    private static MimeMultipart alternative(String text, String html) throws MessagingException {
        MimeMultipart alt = new MimeMultipart("alternative");
        MimeBodyPart plain = new MimeBodyPart();
        plain.setText(text, CHARSET);
        MimeBodyPart rich = new MimeBodyPart();
        rich.setText(html, CHARSET, "html");
        alt.addBodyPart(plain);
        alt.addBodyPart(rich);
        return alt;
    }

    private static MimeBodyPart attachment(Attachment a) throws MessagingException, IOException {
        if (a.localPath() == null || !Files.isRegularFile(a.localPath())) {
            throw new IOException("Файл вкладення «" + a.fileName() + "» не знайдено");
        }
        MimeBodyPart part = new MimeBodyPart();
        part.attachFile(a.localPath().toFile(), a.mimeType(), null);
        part.setFileName(a.fileName());
        return part;
    }

    static InternetAddress internet(Address a) throws UnsupportedEncodingException {
        return new InternetAddress(a.email(), a.name().isEmpty() ? null : a.name(), CHARSET);
    }

    private static InternetAddress[] internet(List<Address> list) throws UnsupportedEncodingException {
        InternetAddress[] result = new InternetAddress[list.size()];
        for (int i = 0; i < list.size(); i++) {
            result[i] = internet(list.get(i));
        }
        return result;
    }
}
