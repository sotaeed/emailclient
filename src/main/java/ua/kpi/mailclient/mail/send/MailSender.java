package ua.kpi.mailclient.mail.send;

import ua.kpi.mailclient.domain.Account;
import ua.kpi.mailclient.domain.EmailMessage;

/** Надсилання листа. Реалізують SmtpSender і декоратори. */
public interface MailSender {
    SendResult send(EmailMessage message, Account account);
}
