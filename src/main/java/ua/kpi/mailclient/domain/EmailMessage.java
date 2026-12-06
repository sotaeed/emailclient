package ua.kpi.mailclient.domain;

import java.time.Instant;
import java.util.List;

public final class EmailMessage {
    private final Long id;
    private final Long folderId;
    private final String serverUid;
    private final String messageIdHeader;
    private final String inReplyTo;
    private final Address from;
    private final List<Address> to;
    private final List<Address> cc;
    private final List<Address> bcc;
    private final String subject;
    private final String textBody;
    private final String htmlBody;
    private final Instant sentAt;
    private final MessageState state;
    private final Importance importance;
    private final boolean read;
    private final boolean bodyLoaded;
    private final SyncState syncState;
    private final List<Attachment> attachments;
    private final List<Category> categories;

    EmailMessage(MessageBuilder b) {
        this.id = b.id;
        this.folderId = b.folderId;
        this.serverUid = b.serverUid;
        this.messageIdHeader = b.messageIdHeader;
        this.inReplyTo = b.inReplyTo;
        this.from = b.from;
        this.to = List.copyOf(b.to);
        this.cc = List.copyOf(b.cc);
        this.bcc = List.copyOf(b.bcc);
        this.subject = b.subject == null ? "" : b.subject;
        this.textBody = b.textBody;
        this.htmlBody = b.htmlBody;
        this.sentAt = b.sentAt;
        this.state = b.state;
        this.importance = b.importance;
        this.read = b.read;
        this.bodyLoaded = b.bodyLoaded;
        this.syncState = b.syncState;
        this.attachments = List.copyOf(b.attachments);
        this.categories = List.copyOf(b.categories);
    }

    public Long id() { return id; }
    public Long folderId() { return folderId; }
    public String serverUid() { return serverUid; }
    public String messageIdHeader() { return messageIdHeader; }
    public String inReplyTo() { return inReplyTo; }
    public Address from() { return from; }
    public List<Address> to() { return to; }
    public List<Address> cc() { return cc; }
    public List<Address> bcc() { return bcc; }
    public String subject() { return subject; }
    public String textBody() { return textBody; }
    public String htmlBody() { return htmlBody; }
    public Instant sentAt() { return sentAt; }
    public MessageState state() { return state; }
    public Importance importance() { return importance; }
    public boolean isRead() { return read; }
    public boolean isBodyLoaded() { return bodyLoaded; }
    public SyncState syncState() { return syncState; }
    public List<Attachment> attachments() { return attachments; }
    public List<Category> categories() { return categories; }

    public boolean isDraft() {
        return state == MessageState.DRAFT;
    }

    public boolean hasAttachments() {
        return !attachments.isEmpty();
    }

    public String plainText() {
        if (textBody != null && !textBody.isBlank()) {
            return textBody;
        }
        return TextUtil.htmlToPlain(htmlBody);
    }

    public String searchText() {
        String sender = from == null ? "" : from.name() + " " + from.email();
        return TextUtil.normalizeForSearch(subject + " " + sender);
    }

    public MessageBuilder toBuilder() {
        return new MessageBuilder(this);
    }

    public EmailMessage withRead(boolean value) {
        return toBuilder().read(value).restore();
    }

    public EmailMessage withId(long value) {
        return toBuilder().id(value).restore();
    }

    public EmailMessage withImportance(Importance value) {
        return toBuilder().importance(value).restore();
    }

    public EmailMessage withCategories(List<Category> value) {
        return toBuilder().categories(value).restore();
    }

    public EmailMessage withBody(String text, String html) {
        return toBuilder().textBody(text).htmlBody(html).bodyLoaded(true).restore();
    }

    @Override
    public String toString() {
        return "EmailMessage{id=" + id + ", subject='" + subject + "', state=" + state + '}';
    }
}
