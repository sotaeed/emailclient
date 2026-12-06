package ua.kpi.mailclient.mail.send;

import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.MessagingException;
import jakarta.mail.SendFailedException;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.MimeMessage;
import org.eclipse.angus.mail.smtp.SMTPTransport;
import ua.kpi.mailclient.domain.Account;
import ua.kpi.mailclient.domain.EmailMessage;
import ua.kpi.mailclient.domain.Protocol;
import ua.kpi.mailclient.mail.MailException;
import ua.kpi.mailclient.mail.MailSessions;

import java.io.IOException;
import java.util.Arrays;
import java.util.function.Function;

public class SmtpSender implements MailSender {
    private final Function<Account, char[]> passwords;
    private final MimeMessageFactory mimeFactory = new MimeMessageFactory();

    public SmtpSender(Function<Account, char[]> passwords) {
        this.passwords = passwords;
    }

    @Override
    public SendResult send(EmailMessage message, Account account) {
        String host = account.outgoing().host();
        Session session = MailSessions.create(account.outgoing());
        MimeMessage mime;
        try {
            mime = mimeFactory.create(session, message);
        } catch (IOException e) {
            return SendResult.failure(SendResult.Status.FAILED, null,
                    new MailException(MailException.Reason.SERVER, e.getMessage(), e));
        } catch (MessagingException e) {
            return SendResult.failure(SendResult.Status.FAILED, null,
                    new MailException(MailException.Reason.SERVER, "Не вдалося сформувати лист: " + e.getMessage(), e));
        }

        char[] password;
        try {
            password = passwords.apply(account);
        } catch (RuntimeException e) {
            // Пароль не знайдено у сховищі ОС
            return SendResult.failure(SendResult.Status.FAILED, null,
                    new MailException(MailException.Reason.AUTHENTICATION, e.getMessage(), e));
        }

        Transport transport = null;
        boolean connected = false;
        try {
            transport = session.getTransport(MailSessions.secureProtocol(Protocol.SMTP));
            try {
                transport.connect(host, account.outgoing().port(), account.email(), new String(password));
            } finally {
                Arrays.fill(password, '\0');
            }
            connected = true;
            transport.sendMessage(mime, mime.getAllRecipients());
            return SendResult.accepted(lastResponse(transport));
        } catch (SendFailedException e) {
            // 5xx – лист точно не прийнято
            return SendResult.failure(SendResult.Status.REJECTED, lastResponse(transport),
                    new MailException(MailException.Reason.SERVER, rejectionText(e), e));
        } catch (AuthenticationFailedException e) {
            return SendResult.failure(SendResult.Status.FAILED, lastResponse(transport), MailException.from(host, e));
        } catch (MessagingException e) {
            MailException error = MailException.from(host, e);
            if (!connected) {
                return SendResult.failure(SendResult.Status.FAILED, lastResponse(transport), error);
            }
            SendResult.Status status = error.isNetworkProblem() ? SendResult.Status.UNCERTAIN : SendResult.Status.REJECTED;
            return SendResult.failure(status, lastResponse(transport), error);
        } finally {
            Arrays.fill(password, '\0');
            if (transport != null) {
                try {
                    transport.close();
                } catch (MessagingException ignored) {
                    // з'єднання вже закрите
                }
            }
        }
    }

    private static String lastResponse(Transport transport) {
        if (transport instanceof SMTPTransport smtp && smtp.getLastServerResponse() != null) {
            return smtp.getLastServerResponse().strip();
        }
        return null;
    }

    private static String rejectionText(SendFailedException e) {
        StringBuilder sb = new StringBuilder();
        if (e.getInvalidAddresses() != null && e.getInvalidAddresses().length > 0) {
            sb.append("Адреси, які сервер не прийняв: ");
            for (int i = 0; i < e.getInvalidAddresses().length; i++) {
                sb.append(i == 0 ? "" : ", ").append(e.getInvalidAddresses()[i]);
            }
            sb.append('.');
        } else {
            sb.append(e.getMessage() == null ? "Сервер відхилив лист." : e.getMessage().strip());
        }
        return sb.toString();
    }
}
