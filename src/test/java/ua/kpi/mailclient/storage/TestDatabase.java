package ua.kpi.mailclient.storage;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;

public final class TestDatabase {
    private static Path home;

    private TestDatabase() {
    }

    public static Database open() {
        try {
            home = Files.createTempDirectory("mailclient-test");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        System.setProperty("mailclient.home", home.toString());
        return Database.getInstance();
    }

    public static void close() {
        Database.getInstance().close();
        try (var files = Files.walk(home)) {
            files.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (IOException ignored) {
            // залишки тимчасових файлів не впливають на результат тестів
        }
    }

    public static Path home() {
        return home;
    }

    public static void clear() {
        Database.getInstance().inTransaction(c -> {
            try (var st = c.createStatement()) {
                st.execute("DELETE FROM account");
                st.execute("DELETE FROM address");
                st.execute("DELETE FROM setting");
                st.execute("DELETE FROM trusted_sender");
            }
            return null;
        });
    }
}
