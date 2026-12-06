package ua.kpi.mailclient.mail;

import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.FolderClosedException;
import jakarta.mail.FolderNotFoundException;
import jakarta.mail.StoreClosedException;

import javax.net.ssl.SSLException;
import java.io.Serial;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.security.cert.CertificateException;

public class MailException extends RuntimeException {
    @Serial
    private static final long serialVersionUID = 1L;

    public enum Reason {
        AUTHENTICATION,
        UNREACHABLE,
        CONNECTION_LOST,
        TLS,
        SERVER
    }

    private final Reason reason;

    public MailException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public MailException(Reason reason, String message, Throwable cause) {
        super(message, cause);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }

    public boolean isNetworkProblem() {
        return reason == Reason.UNREACHABLE || reason == Reason.CONNECTION_LOST;
    }

    public static MailException from(String host, Exception e) {
        if (e instanceof MailException me) {
            return me;
        }
        if (e instanceof AuthenticationFailedException) {
            return new MailException(Reason.AUTHENTICATION,
                    "Сервер " + host + " відхилив ім'я користувача або пароль", e);
        }
        if (e instanceof FolderNotFoundException) {
            return new MailException(Reason.SERVER, "Папку не знайдено на сервері " + host, e);
        }
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof UnknownHostException || t instanceof ConnectException || t instanceof NoRouteToHostException) {
                return new MailException(Reason.UNREACHABLE, "Немає з'єднання із сервером " + host
                        + ". Перевірте підключення до інтернету; збережені листи доступні для перегляду.", e);
            }
            if (t instanceof SSLException || t instanceof CertificateException) {
                return new MailException(Reason.TLS,
                        "Не вдалося встановити захищене з'єднання із сервером " + host, e);
            }
            if (t instanceof SocketTimeoutException || t instanceof SocketException
                    || t instanceof FolderClosedException || t instanceof StoreClosedException) {
                return new MailException(Reason.CONNECTION_LOST, "З'єднання із сервером " + host
                        + " перервано. Операцію буде повторено під час наступної синхронізації.", e);
            }
        }
        String detail = e.getMessage() == null || e.getMessage().isBlank() ? e.getClass().getSimpleName() : e.getMessage();
        return new MailException(Reason.SERVER, "Помилка сервера " + host + ": " + detail, e);
    }
}
