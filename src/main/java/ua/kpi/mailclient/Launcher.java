package ua.kpi.mailclient;

import ua.kpi.mailclient.mail.MailSessions;

/** Запуск без успадкування від Application, щоб jar працював без --module-path. */
public final class Launcher {
    private Launcher() {
    }

    public static void main(String[] args) {
        AppPaths.ensureDirectories();
        // Каталог журналів потрібен logback.xml ще до створення першого логера.
        System.setProperty("mailclient.logs", AppPaths.logsDir().toString());
        MailSessions.configureMime();
        MailClientApp.main(args);
    }
}
