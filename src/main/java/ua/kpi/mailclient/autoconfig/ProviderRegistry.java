package ua.kpi.mailclient.autoconfig;

import ua.kpi.mailclient.domain.Protocol;
import ua.kpi.mailclient.domain.ServerSettings;
import ua.kpi.mailclient.storage.Database;
import ua.kpi.mailclient.storage.JdbcRepository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Locale;
import java.util.Optional;

public class ProviderRegistry extends JdbcRepository<ProviderPreset> {
    public ProviderRegistry(Database db) {
        super(db);
    }

    @Override
    protected ProviderPreset map(ResultSet rs) throws SQLException {
        return new ProviderPreset(
                rs.getLong("id"),
                rs.getString("domain"),
                rs.getString("name"),
                server(Protocol.IMAP, rs.getString("imap_host"), rs.getInt("imap_port")),
                server(Protocol.POP3, rs.getString("pop3_host"), rs.getInt("pop3_port")),
                server(Protocol.SMTP, rs.getString("smtp_host"), rs.getInt("smtp_port")));
    }

    private static ServerSettings server(Protocol protocol, String host, int port) {
        return host == null ? null : new ServerSettings(protocol, host, port);
    }

    public Optional<ProviderPreset> findByEmail(String email) {
        if (email == null || !email.contains("@")) {
            return Optional.empty();
        }
        String domain = email.substring(email.lastIndexOf('@') + 1).strip().toLowerCase(Locale.ROOT);
        return db.read(c -> one(c, "SELECT * FROM provider WHERE domain = ?", domain));
    }
}
