package ua.kpi.mailclient.storage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

public class SchemaMigrator {
    private static final Logger log = LoggerFactory.getLogger(SchemaMigrator.class);

    static final List<String> SCRIPTS = List.of(
            "V1__schema.sql",
            "V2__providers.sql",
            "V3__settings.sql"
    );

    public void migrate(Connection c) throws SQLException {
        int current = userVersion(c);
        if (current > SCRIPTS.size()) {
            throw new SQLException("Базу даних створено новішою версією програми (схема v" + current + ")");
        }
        if (current == SCRIPTS.size()) {
            return;
        }
        boolean autoCommit = c.getAutoCommit();
        c.setAutoCommit(false);
        try (Statement st = c.createStatement()) {
            for (int i = current; i < SCRIPTS.size(); i++) {
                for (String sql : split(load(SCRIPTS.get(i)))) {
                    st.execute(sql);
                }
                st.execute("PRAGMA user_version = " + (i + 1));
                log.info("Застосовано міграцію {}", SCRIPTS.get(i));
            }
            c.commit();
        } catch (SQLException | RuntimeException e) {
            c.rollback();
            throw e;
        } finally {
            c.setAutoCommit(autoCommit);
        }
    }

    public static int latestVersion() {
        return SCRIPTS.size();
    }

    static int userVersion(Connection c) throws SQLException {
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("PRAGMA user_version")) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }

    private static String load(String name) {
        try (InputStream in = SchemaMigrator.class.getResourceAsStream("/db/" + name)) {
            if (in == null) {
                throw new IllegalStateException("Не знайдено скрипт міграції /db/" + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Не вдалося прочитати /db/" + name, e);
        }
    }

    static List<String> split(String script) {
        StringBuilder clean = new StringBuilder();
        for (String line : script.split("\\R")) {
            if (!line.strip().startsWith("--")) {
                clean.append(line).append('\n');
            }
        }
        List<String> statements = new ArrayList<>();
        for (String part : clean.toString().split(";")) {
            if (!part.isBlank()) {
                statements.add(part.strip());
            }
        }
        return statements;
    }
}
