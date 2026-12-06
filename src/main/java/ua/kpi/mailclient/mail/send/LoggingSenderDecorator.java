package ua.kpi.mailclient.mail.send;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ua.kpi.mailclient.domain.Account;
import ua.kpi.mailclient.domain.Attachment;
import ua.kpi.mailclient.domain.EmailMessage;

public class LoggingSenderDecorator extends SenderDecorator {
    private static final Logger log = LoggerFactory.getLogger(LoggingSenderDecorator.class);

    public LoggingSenderDecorator(MailSender wrapped) {
        super(wrapped);
    }

    @Override
    public SendResult send(EmailMessage message, Account account) {
        int recipients = message.to().size() + message.cc().size() + message.bcc().size();
        long size = approximateSize(message);
        long start = System.nanoTime();
        SendResult result = super.send(message, account);
        long ms = (System.nanoTime() - start) / 1_000_000;
        if (result.isAccepted()) {
            log.info("Надсилання через {}: одержувачів {}, вкладень {}, ~{} КБ, результат {}, відповідь «{}», {} мс",
                    account.outgoing().host(), recipients, message.attachments().size(), size / 1024,
                    result.status(), result.serverResponse(), ms);
        } else {
            log.warn("Надсилання через {}: одержувачів {}, вкладень {}, ~{} КБ, результат {}, відповідь «{}», причина: {}, {} мс",
                    account.outgoing().host(), recipients, message.attachments().size(), size / 1024,
                    result.status(), result.serverResponse(),
                    result.error() == null ? "-" : result.error().reason(), ms);
        }
        return result;
    }

    static long approximateSize(EmailMessage m) {
        long size = 0;
        if (m.textBody() != null) {
            size += m.textBody().length() * 2L;
        }
        if (m.htmlBody() != null) {
            size += m.htmlBody().length() * 2L;
        }
        for (Attachment a : m.attachments()) {
            size += a.size();
        }
        return size;
    }
}
