package ua.kpi.mailclient.autoconfig;

import ua.kpi.mailclient.domain.Protocol;
import ua.kpi.mailclient.domain.ServerSettings;

import java.util.ArrayList;
import java.util.List;

public record ProviderPreset(long id, String domain, String name, ServerSettings imap, ServerSettings pop3, ServerSettings smtp) {
    public ServerSettings preferredIncoming() {
        return imap != null ? imap : pop3;
    }

    public ServerSettings incoming(Protocol protocol) {
        return switch (protocol) {
            case IMAP -> imap;
            case POP3 -> pop3;
            case SMTP -> null;
        };
    }

    public List<Protocol> incomingProtocols() {
        List<Protocol> result = new ArrayList<>();
        if (imap != null) {
            result.add(Protocol.IMAP);
        }
        if (pop3 != null) {
            result.add(Protocol.POP3);
        }
        return result;
    }
}
