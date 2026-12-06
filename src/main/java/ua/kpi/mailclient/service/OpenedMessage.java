package ua.kpi.mailclient.service;

import ua.kpi.mailclient.domain.EmailMessage;
import ua.kpi.mailclient.mail.MailException;

public record OpenedMessage(EmailMessage message, MailException bodyError) {
}
