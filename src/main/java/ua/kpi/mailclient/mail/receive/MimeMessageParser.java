package ua.kpi.mailclient.mail.receive;

import jakarta.mail.Flags;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.internet.ContentType;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimePart;
import jakarta.mail.internet.MimeUtility;
import ua.kpi.mailclient.domain.Address;
import ua.kpi.mailclient.domain.Attachment;
import ua.kpi.mailclient.domain.EmailMessage;
import ua.kpi.mailclient.domain.Importance;
import ua.kpi.mailclient.domain.MessageBuilder;
import ua.kpi.mailclient.domain.MessageState;
import ua.kpi.mailclient.domain.SyncState;

import java.io.IOException;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MimeMessageParser {
    static final int MAX_INLINE_IMAGE = 2 * 1024 * 1024;

    public static final String[] EXTRA_HEADERS = {"In-Reply-To", "X-Priority", "Importance", "Priority"};

    public EmailMessage parseHeaders(Message msg, long folderId, String serverUid) throws MessagingException, IOException {
        Parts parts = new Parts();
        walk(msg, "", false, null, parts);
        return envelope(msg, folderId, serverUid)
                .attachments(parts.attachments)
                .bodyLoaded(false)
                .restore();
    }

    public EmailMessage parseFull(Message msg, long folderId, String serverUid, AttachmentSink sink)
            throws MessagingException, IOException {
        Parts parts = new Parts();
        walk(msg, "", true, sink, parts);
        return envelope(msg, folderId, serverUid)
                .textBody(parts.text)
                .htmlBody(parts.htmlWithInlineImages())
                .attachments(parts.attachments)
                .bodyLoaded(true)
                .restore();
    }

    public MessageBody extractBody(Part msg) throws MessagingException, IOException {
        Parts parts = new Parts();
        walk(msg, "", true, null, parts);
        return new MessageBody(parts.text, parts.htmlWithInlineImages());
    }

    public static Part findPart(Part root, String partRef) throws MessagingException, IOException {
        Part current = root;
        if (partRef == null || partRef.isEmpty()) {
            return current;
        }
        for (String index : partRef.split("\\.")) {
            if (!(current.getContent() instanceof Multipart mp)) {
                throw new MessagingException("Частину листа " + partRef + " не знайдено");
            }
            current = mp.getBodyPart(Integer.parseInt(index));
        }
        return current;
    }

    private MessageBuilder envelope(Message msg, long folderId, String serverUid) throws MessagingException {
        MessageBuilder b = new MessageBuilder()
                .folderId(folderId)
                .serverUid(serverUid)
                .state(MessageState.RECEIVED)
                .syncState(SyncState.SYNCED)
                .subject(msg.getSubject() == null ? "" : msg.getSubject())
                .sentAt(date(msg))
                .importance(importance(msg))
                .read(msg.isSet(Flags.Flag.SEEN))
                .inReplyTo(firstHeader(msg, "In-Reply-To"));
        if (msg instanceof MimeMessage mm) {
            b.messageIdHeader(mm.getMessageID());
        }
        List<Address> from = addresses(msg, null);
        if (!from.isEmpty()) {
            b.from(from.get(0));
        }
        b.to(addresses(msg, Message.RecipientType.TO));
        b.cc(addresses(msg, Message.RecipientType.CC));
        b.bcc(addresses(msg, Message.RecipientType.BCC));
        return b;
    }

    private static Instant date(Message msg) throws MessagingException {
        if (msg.getSentDate() != null) {
            return msg.getSentDate().toInstant();
        }
        if (msg.getReceivedDate() != null) {
            return msg.getReceivedDate().toInstant();
        }
        return Instant.now();
    }

    private static List<Address> addresses(Message msg, Message.RecipientType type) {
        List<Address> result = new ArrayList<>();
        jakarta.mail.Address[] raw;
        try {
            raw = type == null ? msg.getFrom() : msg.getRecipients(type);
        } catch (MessagingException e) {
            return result;
        }
        if (raw == null) {
            return result;
        }
        for (jakarta.mail.Address a : raw) {
            if (a instanceof InternetAddress ia && ia.getAddress() != null && Address.isValidEmail(ia.getAddress())) {
                result.add(new Address(ia.getAddress(), ia.getPersonal()));
            }
        }
        return result;
    }

    static Importance importance(Part msg) throws MessagingException {
        String xPriority = firstHeader(msg, "X-Priority");
        if (xPriority != null && !xPriority.isEmpty()) {
            char c = xPriority.charAt(0);
            if (c == '1' || c == '2') {
                return Importance.HIGH;
            }
            if (c == '4' || c == '5') {
                return Importance.LOW;
            }
        }
        String value = firstHeader(msg, "Importance");
        if (value == null) {
            value = firstHeader(msg, "Priority");
        }
        if (value != null) {
            value = value.toLowerCase(Locale.ROOT);
            if (value.startsWith("high") || value.startsWith("urgent")) {
                return Importance.HIGH;
            }
            if (value.startsWith("low") || value.startsWith("non-urgent")) {
                return Importance.LOW;
            }
        }
        return Importance.NORMAL;
    }

    private static String firstHeader(Part part, String name) throws MessagingException {
        String[] values = part.getHeader(name);
        return values == null || values.length == 0 || values[0] == null ? null : values[0].strip();
    }

    private static final class Parts {
        private String text;
        private String html;
        private final List<Attachment> attachments = new ArrayList<>();
        private final Map<String, String> inline = new HashMap<>();

        String htmlWithInlineImages() {
            if (html == null || inline.isEmpty()) {
                return html;
            }
            Matcher m = CID.matcher(html);
            StringBuilder sb = new StringBuilder();
            while (m.find()) {
                String uri = inline.get(normalizeCid(m.group(1)));
                m.appendReplacement(sb, Matcher.quoteReplacement(uri == null ? m.group() : uri));
            }
            m.appendTail(sb);
            return sb.toString();
        }
    }

    private static final Pattern CID = Pattern.compile("(?i)cid:([^\"'\\s)>]+)");

    private static String normalizeCid(String id) {
        String s = id.strip();
        if (s.startsWith("<") && s.endsWith(">")) {
            s = s.substring(1, s.length() - 1);
        }
        try {
            s = java.net.URLDecoder.decode(s, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            // залишаємо як є
        }
        return s.toLowerCase(Locale.ROOT);
    }

    private void walk(Part part, String path, boolean readText, AttachmentSink sink, Parts acc)
            throws MessagingException, IOException {
        if (part.isMimeType("multipart/*")) {
            Object content = part.getContent();
            if (content instanceof Multipart mp) {
                for (int i = 0; i < mp.getCount(); i++) {
                    walk(mp.getBodyPart(i), path.isEmpty() ? Integer.toString(i) : path + "." + i, readText, sink, acc);
                }
                return;
            }
        }
        if (isAttachment(part)) {
            acc.attachments.add(attachment(part, path, sink));
            if (readText && isEmbeddedImage(part)) {
                // Gmail: вставлені в текст картинки приходять як вкладення з Content-ID
                inlineImage(part, acc);
            }
            return;
        }
        if (!readText) {
            return;
        }
        if (isEmbeddedImage(part)) {
            inlineImage(part, acc);
            return;
        }
        if (acc.text == null && part.isMimeType("text/plain")) {
            acc.text = readText(part);
        } else if (acc.html == null && part.isMimeType("text/html")) {
            acc.html = readText(part);
        }
    }

    static boolean isAttachment(Part part) throws MessagingException {
        String disposition = part.getDisposition();
        if (Part.ATTACHMENT.equalsIgnoreCase(disposition) || part.isMimeType("message/rfc822")) {
            return true;
        }
        if (isEmbeddedImage(part)) {
            return false;
        }
        if (fileName(part) != null) {
            return true;
        }
        return !part.isMimeType("text/*") && !part.isMimeType("multipart/*");
    }

    private static boolean isEmbeddedImage(Part part) throws MessagingException {
        return part.isMimeType("image/*") && part instanceof MimePart mp && mp.getContentID() != null;
    }

    private static void inlineImage(Part part, Parts acc) throws MessagingException, IOException {
        String cid = ((MimePart) part).getContentID();
        if (cid == null || part.getSize() > MAX_INLINE_IMAGE * 4 / 3 + 1024) {
            return;
        }
        byte[] data;
        try (InputStream in = part.getInputStream()) {
            data = in.readNBytes(MAX_INLINE_IMAGE + 1);
        }
        if (data.length > MAX_INLINE_IMAGE) {
            return;
        }
        acc.inline.put(normalizeCid(cid), "data:" + baseType(part) + ";base64," + Base64.getEncoder().encodeToString(data));
    }

    private static Attachment attachment(Part part, String path, AttachmentSink sink) throws MessagingException, IOException {
        String name = fileName(part);
        if (name == null && part.isMimeType("message/rfc822")) {
            name = "message.eml";
        }
        long size = Math.max(0, part.getSize());
        Path local = null;
        if (sink != null) {
            try (InputStream in = part.getInputStream()) {
                local = sink.save(name == null ? "attachment" : name, in);
            }
            size = Files.size(local);
        }
        return new Attachment(null, name, baseType(part), size, path, local);
    }

    static String fileName(Part part) {
        try {
            String name = part.getFileName();
            if (name == null || name.isBlank()) {
                return null;
            }
            name = name.strip();
            if (name.contains("=?")) {
                try {
                    name = MimeUtility.decodeText(name);
                } catch (UnsupportedEncodingException e) {
                    // залишаємо назву як є
                }
            }
            return name;
        } catch (MessagingException e) {
            return null;
        }
    }

    private static String baseType(Part part) {
        try {
            return new ContentType(part.getContentType()).getBaseType().toLowerCase(Locale.ROOT);
        } catch (MessagingException | RuntimeException e) {
            return "application/octet-stream";
        }
    }

    private static String readText(Part part) throws MessagingException, IOException {
        try {
            Object content = part.getContent();
            if (content instanceof String s) {
                return s;
            }
        } catch (UnsupportedEncodingException e) {
            // невідоме кодування – читаємо байти нижче
        }
        try (InputStream in = part.getInputStream()) {
            return new String(in.readAllBytes(), charset(part));
        }
    }

    private static Charset charset(Part part) {
        try {
            String name = new ContentType(part.getContentType()).getParameter("charset");
            return name == null ? StandardCharsets.UTF_8 : Charset.forName(name);
        } catch (MessagingException | RuntimeException e) {
            return StandardCharsets.UTF_8;
        }
    }
}
