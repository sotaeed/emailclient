package ua.kpi.mailclient.mail.send;

import ua.kpi.mailclient.domain.Account;
import ua.kpi.mailclient.domain.EmailMessage;

import java.util.Objects;

/** Базовий декоратор: делегує виклик обгорнутому MailSender. */
public abstract class SenderDecorator implements MailSender {
    protected final MailSender wrapped;

    protected SenderDecorator(MailSender wrapped) {
        this.wrapped = Objects.requireNonNull(wrapped, "wrapped");
    }

    @Override
    public SendResult send(EmailMessage message, Account account) {
        return wrapped.send(message, account);
    }
}
