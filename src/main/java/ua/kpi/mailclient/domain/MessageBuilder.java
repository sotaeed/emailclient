package ua.kpi.mailclient.domain;

import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Builder для EmailMessage. */
public class MessageBuilder {
    public static final long MAX_ATTACHMENTS_SIZE = 25L * 1024 * 1024;

    private static final DateTimeFormatter QUOTE_DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
    private static final Pattern RE_PREFIX = Pattern.compile("(?i)^re:\\s*.*");
    private static final Pattern FWD_PREFIX = Pattern.compile("(?i)^(fwd?|пересл\\.?):\\s*.*");

    Long id;
    Long folderId;
    String serverUid;
    String messageIdHeader;
    String inReplyTo;
    Address from;
    final List<Address> to = new ArrayList<>();
    final List<Address> cc = new ArrayList<>();
    final List<Address> bcc = new ArrayList<>();
    String subject = "";
    String textBody;
    String htmlBody;
    Instant sentAt;
    MessageState state;
    Importance importance = Importance.NORMAL;
    boolean read;
    boolean bodyLoaded = true;
    SyncState syncState = SyncState.SYNCED;
    final List<Attachment> attachments = new ArrayList<>();
    final List<Category> categories = new ArrayList<>();

    public MessageBuilder() {
    }

    MessageBuilder(EmailMessage m) {
        id = m.id();
        folderId = m.folderId();
        serverUid = m.serverUid();
        messageIdHeader = m.messageIdHeader();
        inReplyTo = m.inReplyTo();
        from = m.from();
        to.addAll(m.to());
        cc.addAll(m.cc());
        bcc.addAll(m.bcc());
        subject = m.subject();
        textBody = m.textBody();
        htmlBody = m.htmlBody();
        sentAt = m.sentAt();
        state = m.state();
        importance = m.importance();
        read = m.isRead();
        bodyLoaded = m.isBodyLoaded();
        syncState = m.syncState();
        attachments.addAll(m.attachments());
        categories.addAll(m.categories());
    }

    public MessageBuilder to(Address... addresses) {
        to.addAll(Arrays.asList(addresses));
        return this;
    }

    public MessageBuilder to(Collection<Address> addresses) {
        to.addAll(addresses);
        return this;
    }

    public MessageBuilder cc(Address... addresses) {
        cc.addAll(Arrays.asList(addresses));
        return this;
    }

    public MessageBuilder cc(Collection<Address> addresses) {
        cc.addAll(addresses);
        return this;
    }

    public MessageBuilder bcc(Address... addresses) {
        bcc.addAll(Arrays.asList(addresses));
        return this;
    }

    public MessageBuilder bcc(Collection<Address> addresses) {
        bcc.addAll(addresses);
        return this;
    }

    public MessageBuilder subject(String value) {
        subject = value == null ? "" : value;
        return this;
    }

    public MessageBuilder textBody(String value) {
        textBody = value;
        return this;
    }

    public MessageBuilder htmlBody(String value) {
        htmlBody = value;
        return this;
    }

    public MessageBuilder attach(Path file) {
        attachments.add(Attachment.fromFile(file));
        return this;
    }

    public MessageBuilder attachment(Attachment value) {
        attachments.add(value);
        return this;
    }

    public MessageBuilder attachments(Collection<Attachment> values) {
        attachments.clear();
        attachments.addAll(values);
        return this;
    }

    public MessageBuilder importance(Importance value) {
        importance = value == null ? Importance.NORMAL : value;
        return this;
    }

    public MessageBuilder inReplyTo(String messageId) {
        inReplyTo = messageId;
        return this;
    }

    public MessageBuilder id(Long value) {
        id = value;
        return this;
    }

    public MessageBuilder folderId(Long value) {
        folderId = value;
        return this;
    }

    public MessageBuilder serverUid(String value) {
        serverUid = value;
        return this;
    }

    public MessageBuilder messageIdHeader(String value) {
        messageIdHeader = value;
        return this;
    }

    public MessageBuilder from(Address value) {
        from = value;
        return this;
    }

    public MessageBuilder sentAt(Instant value) {
        sentAt = value;
        return this;
    }

    public MessageBuilder state(MessageState value) {
        state = value;
        return this;
    }

    public MessageBuilder read(boolean value) {
        read = value;
        return this;
    }

    public MessageBuilder bodyLoaded(boolean value) {
        bodyLoaded = value;
        return this;
    }

    public MessageBuilder syncState(SyncState value) {
        syncState = value == null ? SyncState.SYNCED : value;
        return this;
    }

    public MessageBuilder categories(Collection<Category> values) {
        categories.clear();
        categories.addAll(values);
        return this;
    }

    public EmailMessage build() {
        if (state == null) {
            state = MessageState.OUTBOX;
        }
        if (state == MessageState.OUTBOX) {
            validateForSending();
        }
        return new EmailMessage(this);
    }

    public EmailMessage buildDraft() {
        state = MessageState.DRAFT;
        return new EmailMessage(this);
    }

    public EmailMessage restore() {
        if (state == null) {
            throw new IllegalStateException("Для відновлення листа потрібно вказати його стан");
        }
        return new EmailMessage(this);
    }

    private void validateForSending() {
        if (to.isEmpty() && cc.isEmpty() && bcc.isEmpty()) {
            throw new InvalidMessageException("Вкажіть хоча б одного одержувача");
        }
        long total = attachments.stream().mapToLong(Attachment::size).sum();
        if (total > MAX_ATTACHMENTS_SIZE) {
            throw new InvalidMessageException("Загальний розмір вкладень перевищує 25 МБ");
        }
    }

    public static MessageBuilder replyTo(EmailMessage original, boolean replyAll, String ownEmail) {
        MessageBuilder b = new MessageBuilder();
        if (original.from() != null) {
            b.to(original.from());
        }
        if (replyAll) {
            List<Address> others = new ArrayList<>(original.to());
            others.addAll(original.cc());
            for (Address a : others) {
                boolean isOwn = a.sameEmail(ownEmail);
                boolean already = b.to.stream().anyMatch(x -> x.sameEmail(a.email()))
                        || b.cc.stream().anyMatch(x -> x.sameEmail(a.email()));
                if (!isOwn && !already) {
                    b.cc(a);
                }
            }
        }
        String s = original.subject();
        b.subject(RE_PREFIX.matcher(s).matches() ? s : "Re: " + s);
        b.textBody("\n\n" + quoteHeader(original) + "\n" + quote(original.plainText()));
        b.inReplyTo(original.messageIdHeader());
        return b;
    }

    public static MessageBuilder forward(EmailMessage original) {
        MessageBuilder b = new MessageBuilder();
        String s = original.subject();
        b.subject(FWD_PREFIX.matcher(s).matches() ? s : "Fwd: " + s);
        String header = "---------- Переслане повідомлення ----------\n"
                + "Від: " + (original.from() == null ? "" : original.from()) + "\n"
                + "Дата: " + formatDate(original.sentAt()) + "\n"
                + "Тема: " + s + "\n"
                + "Кому: " + original.to().stream().map(Address::toString).collect(Collectors.joining(", ")) + "\n";
        b.textBody("\n\n" + header + "\n" + original.plainText());
        for (Attachment a : original.attachments()) {
            b.attachment(a.withId(null));
        }
        return b;
    }

    public static MessageBuilder fromDraft(EmailMessage draft) {
        return draft.toBuilder();
    }

    private static String quoteHeader(EmailMessage m) {
        String who = m.from() == null ? "Невідомий відправник" : m.from().toString();
        return formatDate(m.sentAt()) + ", " + who + " пише:";
    }

    private static String quote(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        return Arrays.stream(text.split("\\R", -1))
                .map(line -> line.startsWith(">") ? ">" + line : "> " + line)
                .collect(Collectors.joining("\n"));
    }

    private static String formatDate(Instant instant) {
        return instant == null ? "" : QUOTE_DATE.format(instant.atZone(ZoneId.systemDefault()));
    }
}
