package ua.kpi.mailclient.mail;

import jakarta.mail.Session;
import ua.kpi.mailclient.domain.Protocol;
import ua.kpi.mailclient.domain.ServerSettings;

import java.util.Properties;

public final class MailSessions {
    public static final int TIMEOUT_MS = 20_000;

    private MailSessions() {
    }

    public static String secureProtocol(Protocol protocol) {
        return switch (protocol) {
            case IMAP -> "imaps";
            case POP3 -> "pop3s";
            case SMTP -> "smtps";
        };
    }

    public static void configureMime() {
        System.setProperty("mail.mime.encodefilename", "true");
        System.setProperty("mail.mime.decodefilename", "true");
    }

    public static Session create(ServerSettings server) {
        String proto = secureProtocol(server.protocol());
        String p = "mail." + proto + ".";
        Properties props = new Properties();
        props.put(p + "host", server.host());
        props.put(p + "port", String.valueOf(server.port()));
        props.put(p + "ssl.enable", "true");
        props.put(p + "ssl.checkserveridentity", "true");
        props.put(p + "connectiontimeout", String.valueOf(TIMEOUT_MS));
        props.put(p + "timeout", String.valueOf(TIMEOUT_MS));
        props.put(p + "writetimeout", String.valueOf(TIMEOUT_MS));
        if (server.protocol() == Protocol.SMTP) {
            props.put(p + "auth", "true");
        }
        if (server.protocol() == Protocol.IMAP) {
            // щоб відкриття тексту не позначало лист прочитаним
            props.put(p + "peek", "true");
        }
        // нестрогий розбір адрес
        props.put("mail.mime.address.strict", "false");
        props.put("mail.mime.charset", "UTF-8");
        return Session.getInstance(props);
    }
}
