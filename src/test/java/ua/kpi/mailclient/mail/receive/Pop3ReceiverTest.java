package ua.kpi.mailclient.mail.receive;

import org.junit.jupiter.api.Test;
import ua.kpi.mailclient.domain.Account;
import ua.kpi.mailclient.domain.Address;
import ua.kpi.mailclient.domain.EmailMessage;
import ua.kpi.mailclient.domain.MessageBuilder;
import ua.kpi.mailclient.domain.MessageState;
import ua.kpi.mailclient.domain.Protocol;
import ua.kpi.mailclient.domain.ServerSettings;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Pop3ReceiverTest {
    private static final Account GMAIL = new Account(1L, null, "me@gmail.com", "",
            new ServerSettings(Protocol.POP3, "pop.gmail.com", 995),
            new ServerSettings(Protocol.SMTP, "smtp.gmail.com", 465), "EmailClient:me@gmail.com");

    private static EmailMessage message(String from, String to) {
        return new MessageBuilder().from(Address.of(from)).to(Address.of(to)).subject("Тест")
                .state(MessageState.RECEIVED).restore();
    }

    @Test
    void ownMessageToOthersIsSent() {
        assertTrue(Pop3Receiver.isSentByOwner(GMAIL, message("Me@Gmail.com", "olena@ukr.net")));
    }

    @Test
    void incomingAndSelfAddressedMessagesStayInInbox() {
        assertFalse(Pop3Receiver.isSentByOwner(GMAIL, message("olena@ukr.net", "me@gmail.com")));
        assertFalse(Pop3Receiver.isSentByOwner(GMAIL, message("me@gmail.com", "me@gmail.com")));
        assertFalse(Pop3Receiver.isSentByOwner(null, message("me@gmail.com", "olena@ukr.net")));
    }
}
