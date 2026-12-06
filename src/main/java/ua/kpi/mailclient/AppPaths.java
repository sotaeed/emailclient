package ua.kpi.mailclient;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class AppPaths {
    private static final String HOME_PROPERTY = "mailclient.home";

    private AppPaths() {
    }

    public static Path home() {
        String override = System.getProperty(HOME_PROPERTY);
        if (override != null && !override.isBlank()) {
            return Path.of(override);
        }
        String appData = System.getenv("APPDATA");
        if (appData != null && !appData.isBlank()) {
            return Path.of(appData, "EmailClient");
        }
        return Path.of(System.getProperty("user.home"), ".emailclient");
    }

    public static Path databaseFile() {
        return home().resolve("mail.db");
    }

    public static Path attachmentsDir() {
        return home().resolve("attachments");
    }

    public static Path logsDir() {
        return home().resolve("logs");
    }

    public static void ensureDirectories() {
        try {
            Files.createDirectories(home());
            Files.createDirectories(attachmentsDir());
            Files.createDirectories(logsDir());
        } catch (IOException e) {
            throw new UncheckedIOException("Не вдалося створити каталог даних " + home(), e);
        }
    }
}
