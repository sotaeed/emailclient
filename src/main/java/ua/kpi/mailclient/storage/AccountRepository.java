package ua.kpi.mailclient.storage;

import ua.kpi.mailclient.domain.Account;
import ua.kpi.mailclient.domain.Protocol;
import ua.kpi.mailclient.domain.ServerSettings;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

public class AccountRepository extends JdbcRepository<Account> {
    public AccountRepository(Database db) {
        super(db);
    }

    @Override
    protected Account map(ResultSet rs) throws SQLException {
        return new Account(
                rs.getLong("id"),
                getLong(rs, "provider_id"),
                rs.getString("email"),
                rs.getString("display_name"),
                new ServerSettings(Protocol.valueOf(rs.getString("in_protocol")), rs.getString("in_host"), rs.getInt("in_port")),
                new ServerSettings(Protocol.SMTP, rs.getString("smtp_host"), rs.getInt("smtp_port")),
                rs.getString("credential_key"));
    }

    public List<Account> findAll() {
        return db.read(c -> list(c, "SELECT * FROM account ORDER BY email"));
    }

    public Optional<Account> findById(long id) {
        return db.read(c -> one(c, "SELECT * FROM account WHERE id = ?", id));
    }

    public Optional<Account> findByEmail(String email) {
        return db.read(c -> one(c, "SELECT * FROM account WHERE email = ?", email.strip()));
    }

    public Account save(Account a) {
        return db.inTransaction(c -> {
            if (a.id() == null) {
                long id = insertReturningId(c,
                        "INSERT INTO account (provider_id, email, display_name, in_protocol, in_host, in_port, "
                                + "smtp_host, smtp_port, credential_key) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id",
                        a.providerId(), a.email(), a.displayName(), a.incoming().protocol(), a.incoming().host(),
                        a.incoming().port(), a.outgoing().host(), a.outgoing().port(), a.credentialKey()).orElseThrow();
                return a.withId(id);
            }
            update(c, "UPDATE account SET provider_id = ?, email = ?, display_name = ?, in_protocol = ?, in_host = ?, "
                            + "in_port = ?, smtp_host = ?, smtp_port = ?, credential_key = ? WHERE id = ?",
                    a.providerId(), a.email(), a.displayName(), a.incoming().protocol(), a.incoming().host(),
                    a.incoming().port(), a.outgoing().host(), a.outgoing().port(), a.credentialKey(), a.id());
            return a;
        });
    }

    public void delete(long id) {
        db.inTransaction(c -> update(c, "DELETE FROM account WHERE id = ?", id));
    }
}
