package ua.kpi.mailclient.storage;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class SettingsRepository {
    private final Database db;

    public SettingsRepository(Database db) {
        this.db = db;
    }

    public Optional<String> get(String key) {
        return db.read(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT value FROM setting WHERE key = ?")) {
                ps.setString(1, key);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? Optional.of(rs.getString(1)) : Optional.empty();
                }
            }
        });
    }

    public void put(String key, String value) {
        db.inTransaction(c -> {
            try (PreparedStatement ps = c.prepareStatement(value == null
                    ? "DELETE FROM setting WHERE key = ?"
                    : "INSERT INTO setting (key, value) VALUES (?, ?) ON CONFLICT (key) DO UPDATE SET value = excluded.value")) {
                ps.setString(1, key);
                if (value != null) {
                    ps.setString(2, value);
                }
                return ps.executeUpdate();
            }
        });
    }

    public List<String> trustedSenders() {
        return db.read(c -> {
            List<String> result = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement("SELECT email FROM trusted_sender ORDER BY email COLLATE NOCASE");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(rs.getString(1));
                }
            }
            return result;
        });
    }

    public void replaceTrustedSenders(List<String> emails) {
        db.inTransaction(c -> {
            try (PreparedStatement clear = c.prepareStatement("DELETE FROM trusted_sender")) {
                clear.executeUpdate();
            }
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO trusted_sender (email) VALUES (?) ON CONFLICT DO NOTHING")) {
                for (String email : emails) {
                    ps.setString(1, email);
                    ps.executeUpdate();
                }
            }
            return null;
        });
    }

    public void addTrustedSender(String email) {
        db.inTransaction(c -> {
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO trusted_sender (email) VALUES (?) ON CONFLICT DO NOTHING")) {
                ps.setString(1, email);
                return ps.executeUpdate();
            }
        });
    }

    public boolean isTrusted(String email) {
        return db.read(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT 1 FROM trusted_sender WHERE email = ?")) {
                ps.setString(1, email);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next();
                }
            }
        });
    }
}
