package ua.kpi.mailclient.service;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ua.kpi.mailclient.domain.Address;
import ua.kpi.mailclient.storage.Database;
import ua.kpi.mailclient.storage.SettingsRepository;
import ua.kpi.mailclient.storage.TestDatabase;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SettingsServiceTest {
    private static Database db;
    private SettingsService settings;

    @BeforeAll
    static void openDatabase() {
        db = TestDatabase.open();
    }

    @AfterAll
    static void closeDatabase() {
        TestDatabase.close();
    }

    @BeforeEach
    void prepare() {
        TestDatabase.clear();
        settings = new SettingsService(new SettingsRepository(db));
    }

    @Test
    void defaultsAreUsedUntilChanged() {
        assertEquals(SettingsService.DEFAULT_SYNC_MINUTES, settings.syncIntervalMinutes());
        assertTrue(settings.attachmentsDirectory().isEmpty());
        assertTrue(settings.trustedSenders().isEmpty());
    }

    @Test
    void syncIntervalIsValidated() {
        settings.setSyncIntervalMinutes(15);
        assertEquals(15, settings.syncIntervalMinutes());
        assertThrows(IllegalArgumentException.class, () -> settings.setSyncIntervalMinutes(0));
        assertThrows(IllegalArgumentException.class, () -> settings.setSyncIntervalMinutes(1000));
        assertEquals(15, settings.syncIntervalMinutes());
    }

    @Test
    void attachmentsDirectoryMustExist() throws IOException {
        Path dir = Files.createTempDirectory("attachments-dir");
        settings.setAttachmentsDirectory(dir);
        assertEquals(dir, settings.attachmentsDirectory().orElseThrow());
        Files.delete(dir);
        assertTrue(settings.attachmentsDirectory().isEmpty(), "видалена папка не пропонується");
        settings.setAttachmentsDirectory(null);
        assertTrue(settings.attachmentsDirectory().isEmpty());
    }

    @Test
    void trustedSendersIgnoreCase() {
        settings.setTrustedSenders(List.of("News@Shop.ua", "news@shop.ua", " ivan@ukr.net "));
        assertEquals(List.of("ivan@ukr.net", "news@shop.ua"), settings.trustedSenders());
        assertTrue(settings.isTrusted(new Address("NEWS@shop.ua", "Магазин")));
        assertFalse(settings.isTrusted(Address.of("other@shop.ua")));
        assertFalse(settings.isTrusted(null));

        settings.trust(Address.of("Olena@Gmail.com"));
        assertTrue(settings.isTrusted(Address.of("olena@gmail.com")));
        assertThrows(IllegalArgumentException.class, () -> settings.setTrustedSenders(List.of("не адреса")));
        assertEquals(3, settings.trustedSenders().size());
    }
}
