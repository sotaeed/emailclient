package ua.kpi.mailclient.storage;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AttachmentFileStoreTest {
    @Test
    void unsafeCharactersAndPathsAreRemovedFromFileNames() {
        assertEquals("звіт_ грудень_.pdf", AttachmentFileStore.safeFileName("звіт: грудень?.pdf"));
        assertEquals("passwd", AttachmentFileStore.safeFileName("../../etc/passwd"));
        assertEquals("evil.exe", AttachmentFileStore.safeFileName("C:\\Windows\\evil.exe"));
        assertEquals("attachment", AttachmentFileStore.safeFileName("  ...  "));
        assertEquals("attachment_CON.txt", AttachmentFileStore.safeFileName("CON.txt"));
        assertEquals("attachment", AttachmentFileStore.safeFileName(null));
        String longName = "а".repeat(300) + ".docx";
        String safe = AttachmentFileStore.safeFileName(longName);
        assertEquals(120, safe.length());
        assertTrue(safe.endsWith(".docx"));
    }

    @Test
    void filesWithSameNameDoNotOverwriteEachOther() throws IOException {
        Path root = Files.createTempDirectory("attachments-test");
        try {
            AttachmentFileStore store = new AttachmentFileStore(root);
            Path first = store.save(3, "UIDL:1/2", "звіт.pdf", stream("перший"));
            Path second = store.save(3, "UIDL:1/2", "звіт.pdf", stream("другий"));
            assertEquals("звіт.pdf", first.getFileName().toString());
            assertEquals("звіт (1).pdf", second.getFileName().toString());
            assertEquals("перший", Files.readString(first));
            assertEquals("другий", Files.readString(second));
            assertTrue(first.startsWith(root.resolve("3")));
            assertEquals(first.getParent(), second.getParent());
        } finally {
            try (var files = Files.walk(root)) {
                files.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
    }

    private static ByteArrayInputStream stream(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }
}
