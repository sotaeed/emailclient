package ua.kpi.mailclient.autoconfig;

import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.Store;
import jakarta.mail.Transport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ua.kpi.mailclient.domain.Protocol;
import ua.kpi.mailclient.domain.ServerSettings;
import ua.kpi.mailclient.mail.MailSessions;

import javax.net.ssl.SSLException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.security.cert.CertificateException;

public class ConnectionTester {
    private static final Logger log = LoggerFactory.getLogger(ConnectionTester.class);

    public ConnectionResult test(ServerSettings server, String username, char[] password) {
        Session session = MailSessions.create(server);
        String protocol = MailSessions.secureProtocol(server.protocol());
        try {
            if (server.protocol() == Protocol.SMTP) {
                try (Transport transport = session.getTransport(protocol)) {
                    transport.connect(server.host(), server.port(), username, new String(password));
                }
            } else {
                try (Store store = session.getStore(protocol)) {
                    store.connect(server.host(), server.port(), username, new String(password));
                }
            }
            log.info("Підключення до {} успішне", server);
            return ConnectionResult.ok("Підключення до " + server.host() + " успішне");
        } catch (AuthenticationFailedException e) {
            log.info("Сервер {} відхилив автентифікацію", server);
            return ConnectionResult.failure(ConnectionProblem.AUTHENTICATION,
                    "сервер " + server.host() + " відхилив адресу або пароль");
        } catch (MessagingException e) {
            log.info("Не вдалося підключитися до {}: {}", server, e.toString());
            return classify(server, e);
        }
    }

    static ConnectionResult classify(ServerSettings server, Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof UnknownHostException) {
                return ConnectionResult.failure(ConnectionProblem.UNREACHABLE,
                        "сервер " + server.host() + " не знайдено (перевірте адресу сервера та підключення до інтернету)");
            }
            if (t instanceof ConnectException || t instanceof SocketTimeoutException || t instanceof NoRouteToHostException) {
                return ConnectionResult.failure(ConnectionProblem.UNREACHABLE,
                        "сервер " + server.host() + ":" + server.port() + " не відповідає");
            }
            if (t instanceof SSLException || t instanceof CertificateException) {
                return ConnectionResult.failure(ConnectionProblem.TLS,
                        "не вдалося встановити захищене з'єднання з " + server.host()
                                + " (недійсний сертифікат або сервер не підтримує TLS на цьому порту)");
            }
        }
        String detail = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        return ConnectionResult.failure(ConnectionProblem.OTHER, "помилка підключення до " + server.host() + ": " + detail);
    }
}
