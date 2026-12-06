package ua.kpi.mailclient.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MessageBuilderTest {
    private final EmailMessage received = new MessageBuilder()
            .from(Address.parse("Іван <ivan@ukr.net>"))
            .to(Address.of("me@gmail.com"), Address.of("olena@gmail.com"))
            .cc(Address.of("IVAN@ukr.net"))
            .subject("Звіт")
            .textBody("Рядок 1\nРядок 2")
            .messageIdHeader("<abc@ukr.net>")
            .sentAt(Instant.parse("2026-12-01T10:00:00Z"))
            .state(MessageState.RECEIVED)
            .restore();

    @Test
    void outgoingMessageNeedsRecipient() {
        assertThrows(InvalidMessageException.class, () -> new MessageBuilder().subject("Без адресата").build());
    }

    @Test
    void draftDoesNotNeedRecipient() {
        EmailMessage draft = new MessageBuilder().subject("Чернетка").buildDraft();
        assertTrue(draft.isDraft());
    }

    @Test
    void buildCreatesOutgoingMessage() {
        EmailMessage m = new MessageBuilder().to(Address.of("a@b.ua")).subject("Тест").build();
        assertEquals(MessageState.OUTBOX, m.state());
        assertEquals(Importance.NORMAL, m.importance());
    }

    @Test
    void attachmentsSizeIsLimited() {
        Attachment big = new Attachment(null, "big.bin", null, MessageBuilder.MAX_ATTACHMENTS_SIZE + 1, null, null);
        assertThrows(InvalidMessageException.class,
                () -> new MessageBuilder().to(Address.of("a@b.ua")).attachment(big).build());
    }

    @Test
    void replyAllSkipsOwnAddressAndDuplicates() {
        EmailMessage reply = MessageBuilder.replyTo(received, true, "Me@Gmail.com").buildDraft();
        assertEquals(List.of(Address.parse("Іван <ivan@ukr.net>")), reply.to());
        assertEquals(List.of(Address.of("olena@gmail.com")), reply.cc());
        assertEquals("Re: Звіт", reply.subject());
        assertEquals("<abc@ukr.net>", reply.inReplyTo());
        assertTrue(reply.textBody().contains("> Рядок 1\n> Рядок 2"));
    }

    @Test
    void replyPrefixIsNotDuplicated() {
        EmailMessage again = MessageBuilder.replyTo(received.toBuilder().subject("RE: Звіт").restore(), false, "")
                .buildDraft();
        assertEquals("RE: Звіт", again.subject());
    }

    @Test
    void forwardKeepsAttachments() {
        EmailMessage withFile = received.toBuilder()
                .attachment(new Attachment(5L, "звіт.pdf", "application/pdf", 100, "2", null))
                .restore();
        EmailMessage fwd = MessageBuilder.forward(withFile).buildDraft();
        assertEquals("Fwd: Звіт", fwd.subject());
        assertEquals(1, fwd.attachments().size());
        assertEquals(null, fwd.attachments().get(0).id());
        assertTrue(fwd.to().isEmpty());
    }

    @Test
    void withReadReturnsCopy() {
        EmailMessage read = received.withRead(true);
        assertTrue(read.isRead());
        assertFalse(received.isRead());
    }

    @Test
    void searchTextIsLowerCase() {
        assertEquals("звіт іван ivan@ukr.net", received.searchText());
    }
}
