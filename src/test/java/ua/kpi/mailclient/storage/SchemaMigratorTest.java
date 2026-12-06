package ua.kpi.mailclient.storage;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SchemaMigratorTest {
    @TempDir
    Path tempDir;

    private Connection connection;

    @BeforeEach
    void open() throws SQLException {
        connection = DriverManager.getConnection("jdbc:sqlite:" + tempDir.resolve("test.db"));
        try (Statement st = connection.createStatement()) {
            st.execute("PRAGMA foreign_keys = ON");
        }
        new SchemaMigrator().migrate(connection);
    }

    @AfterEach
    void close() throws SQLException {
        connection.close();
    }

    @Test
    void createsLatestSchemaVersion() throws SQLException {
        assertEquals(SchemaMigrator.latestVersion(), SchemaMigrator.userVersion(connection));
    }

    @Test
    void repeatedMigrationDoesNothing() throws SQLException {
        new SchemaMigrator().migrate(connection);
        assertEquals(4, count("SELECT COUNT(*) FROM provider"));
    }

    @Test
    void providersAreSeeded() throws SQLException {
        assertEquals(1, count("SELECT COUNT(*) FROM provider WHERE domain = 'I.UA' AND imap_host IS NULL"));
    }

    @Test
    void foreignKeysAreEnforced() {
        assertThrows(SQLException.class, () -> exec(
                "INSERT INTO folder (account_id, server_name, display_name, type) VALUES (999, 'INBOX', 'Вхідні', 'INBOX')"));
    }

    @Test
    void duplicateServerMessageIsIgnored() throws SQLException {
        exec("INSERT INTO account (email, in_protocol, in_host, in_port, smtp_host, smtp_port, credential_key) "
                + "VALUES ('test@gmail.com', 'IMAP', 'imap.gmail.com', 993, 'smtp.gmail.com', 465, 'k1')");
        exec("INSERT INTO folder (account_id, server_name, display_name, type) VALUES (1, 'INBOX', 'Вхідні', 'INBOX')");
        String insert = "INSERT INTO message (folder_id, server_uid, subject, state) VALUES (1, '42', 'Привіт', 'RECEIVED') "
                + "ON CONFLICT (folder_id, server_uid) DO NOTHING";
        exec(insert);
        exec(insert);
        assertEquals(1, count("SELECT COUNT(*) FROM message"));
    }

    @Test
    void deletingAccountCascades() throws SQLException {
        duplicateServerMessageIsIgnored();
        exec("DELETE FROM account WHERE id = 1");
        assertEquals(0, count("SELECT COUNT(*) FROM folder"));
        assertEquals(0, count("SELECT COUNT(*) FROM message"));
    }

    @Test
    void splitSkipsComments() {
        assertEquals(2, SchemaMigrator.split("-- коментар; з крапкою з комою\nSELECT 1;\n\nSELECT 2;").size());
    }

    private void exec(String sql) throws SQLException {
        try (Statement st = connection.createStatement()) {
            st.execute(sql);
        }
    }

    private int count(String sql) throws SQLException {
        try (Statement st = connection.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getInt(1);
        }
    }
}
