package ua.kpi.mailclient.mail;

import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.FolderClosedException;
import jakarta.mail.MessagingException;
import org.junit.jupiter.api.Test;

import javax.net.ssl.SSLHandshakeException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MailExceptionTest {
    private static final String HOST = "imap.gmail.com";

    @Test
    void authenticationFailure() {
        MailException e = MailException.from(HOST, new AuthenticationFailedException("[AUTHENTICATIONFAILED] Invalid credentials"));
        assertEquals(MailException.Reason.AUTHENTICATION, e.reason());
        assertFalse(e.isNetworkProblem());
        assertTrue(e.getMessage().contains(HOST));
    }

    @Test
    void networkProblems() {
        MailException unreachable = MailException.from(HOST, new MessagingException("connect", new UnknownHostException(HOST)));
        assertEquals(MailException.Reason.UNREACHABLE, unreachable.reason());
        assertTrue(unreachable.isNetworkProblem());

        MailException timeout = MailException.from(HOST, new MessagingException("read", new SocketTimeoutException("Read timed out")));
        assertEquals(MailException.Reason.CONNECTION_LOST, timeout.reason());
        assertTrue(timeout.isNetworkProblem());

        MailException closed = MailException.from(HOST, new FolderClosedException(null, "* BYE"));
        assertEquals(MailException.Reason.CONNECTION_LOST, closed.reason());
    }

    @Test
    void tlsAndServerErrors() {
        MailException tls = MailException.from(HOST, new MessagingException("ssl", new SSLHandshakeException("PKIX path building failed")));
        assertEquals(MailException.Reason.TLS, tls.reason());

        MailException server = MailException.from(HOST, new MessagingException("NO [OVERQUOTA] Quota exceeded"));
        assertEquals(MailException.Reason.SERVER, server.reason());
        assertTrue(server.getMessage().contains("Quota exceeded"));
    }

    @Test
    void mailExceptionIsPassedThrough() {
        MailException original = new MailException(MailException.Reason.SERVER, "Лист не знайдено");
        assertSame(original, MailException.from(HOST, original));
    }
}
