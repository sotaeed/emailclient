package ua.kpi.mailclient.service;

import ua.kpi.mailclient.domain.Address;
import ua.kpi.mailclient.storage.SettingsRepository;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

public class SettingsService {
    public static final int DEFAULT_SYNC_MINUTES = 5;
    public static final int MIN_SYNC_MINUTES = 1;
    public static final int MAX_SYNC_MINUTES = 120;

    static final String ATTACHMENTS_DIRECTORY = "attachments.directory";
    static final String SYNC_MINUTES = "sync.interval.minutes";

    private final SettingsRepository settings;

    public SettingsService(SettingsRepository settings) {
        this.settings = settings;
    }

    public Optional<Path> attachmentsDirectory() {
        return settings.get(ATTACHMENTS_DIRECTORY).flatMap(SettingsService::toPath).filter(Files::isDirectory);
    }

    public void setAttachmentsDirectory(Path directory) {
        settings.put(ATTACHMENTS_DIRECTORY, directory == null ? null : directory.toString());
    }

    public int syncIntervalMinutes() {
        try {
            int value = Integer.parseInt(settings.get(SYNC_MINUTES).orElse(String.valueOf(DEFAULT_SYNC_MINUTES)));
            return Math.max(MIN_SYNC_MINUTES, Math.min(MAX_SYNC_MINUTES, value));
        } catch (NumberFormatException e) {
            return DEFAULT_SYNC_MINUTES;
        }
    }

    public void setSyncIntervalMinutes(int minutes) {
        if (minutes < MIN_SYNC_MINUTES || minutes > MAX_SYNC_MINUTES) {
            throw new IllegalArgumentException("Інтервал перевірки пошти має бути від " + MIN_SYNC_MINUTES
                    + " до " + MAX_SYNC_MINUTES + " хвилин");
        }
        settings.put(SYNC_MINUTES, String.valueOf(minutes));
    }

    public List<String> trustedSenders() {
        return settings.trustedSenders();
    }

    public void setTrustedSenders(List<String> emails) {
        List<String> normalized = new ArrayList<>();
        for (String e : emails) {
            String email = e.strip().toLowerCase(Locale.ROOT);
            if (!Address.isValidEmail(email)) {
                throw new IllegalArgumentException("Некоректна адреса: " + e);
            }
            if (!normalized.contains(email)) {
                normalized.add(email);
            }
        }
        settings.replaceTrustedSenders(normalized);
    }

    public void trust(Address sender) {
        settings.addTrustedSender(sender.email().toLowerCase(Locale.ROOT));
    }

    public boolean isTrusted(Address sender) {
        return sender != null && settings.isTrusted(sender.email().toLowerCase(Locale.ROOT));
    }

    private static Optional<Path> toPath(String value) {
        try {
            return Optional.of(Path.of(value));
        } catch (InvalidPathException e) {
            return Optional.empty();
        }
    }
}
