package ua.kpi.mailclient.storage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ua.kpi.mailclient.AppPaths;

import java.nio.file.Path;
import org.sqlite.Function;
import ua.kpi.mailclient.domain.TextUtil;
import ua.kpi.mailclient.domain.search.SqlBuilder;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.locks.ReentrantLock;

/** Єдине з'єднання для запису в SQLite (Singleton). */
public final class Database implements AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(Database.class);

    private final String url;
    private final Connection writeConnection;
    private final ReentrantLock writeLock = new ReentrantLock();

    private Database() {
        Path file = AppPaths.databaseFile();
        this.url = "jdbc:sqlite:" + file.toAbsolutePath();
        try {
            this.writeConnection = open();
            try (Statement st = writeConnection.createStatement()) {
                st.execute("PRAGMA journal_mode = WAL");
            }
            new SchemaMigrator().migrate(writeConnection);
            log.info("База даних відкрита: {}", file);
        } catch (SQLException e) {
            throw new DatabaseException("Не вдалося відкрити базу даних " + file, e);
        }
    }

    private static final class Holder {
        private static final Database INSTANCE = new Database();
    }

    public static Database getInstance() {
        return Holder.INSTANCE;
    }

    public Connection readConnection() {
        try {
            Connection c = open();
            try (Statement st = c.createStatement()) {
                st.execute("PRAGMA query_only = ON");
            }
            return c;
        } catch (SQLException e) {
            throw new DatabaseException("Не вдалося відкрити з'єднання для читання", e);
        }
    }

    public <T> T read(SqlWork<T> work) {
        try (Connection c = readConnection()) {
            return work.execute(c);
        } catch (SQLException e) {
            throw new DatabaseException("Помилка читання з бази даних", e);
        }
    }

    public <T> T inTransaction(SqlWork<T> work) {
        writeLock.lock();
        try {
            writeConnection.setAutoCommit(false);
            try {
                T result = work.execute(writeConnection);
                writeConnection.commit();
                return result;
            } catch (SQLException | RuntimeException e) {
                writeConnection.rollback();
                throw e;
            } finally {
                writeConnection.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new DatabaseException("Помилка запису в базу даних", e);
        } finally {
            writeLock.unlock();
        }
    }

    public int schemaVersion() {
        return read(SchemaMigrator::userVersion);
    }

    private Connection open() throws SQLException {
        Connection c = DriverManager.getConnection(url);
        try (Statement st = c.createStatement()) {
            st.execute("PRAGMA foreign_keys = ON");
            st.execute("PRAGMA busy_timeout = 5000");
        }
        registerFunctions(c);
        return c;
    }

    private static void registerFunctions(Connection c) throws SQLException {
        Function.create(c, SqlBuilder.NORMALIZE, new Function() {
            @Override
            protected void xFunc() throws SQLException {
                result(TextUtil.normalizeForSearch(value_text(0)));
            }
        });
    }

    @Override
    public void close() {
        writeLock.lock();
        try {
            writeConnection.close();
        } catch (SQLException e) {
            log.warn("Помилка закриття бази даних", e);
        } finally {
            writeLock.unlock();
        }
    }
}
