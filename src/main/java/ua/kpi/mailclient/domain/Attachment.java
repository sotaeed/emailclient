package ua.kpi.mailclient.domain;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

public record Attachment(Long id, String fileName, String mimeType, long size, String partRef, Path localPath) {
    public Attachment {
        if (fileName == null || fileName.isBlank()) {
            fileName = "attachment";
        }
        mimeType = mimeType == null || mimeType.isBlank() ? "application/octet-stream" : mimeType;
    }

    public static Attachment fromFile(Path file) {
        try {
            String type = Files.probeContentType(file);
            return new Attachment(null, file.getFileName().toString(), type, Files.size(file), null, file);
        } catch (IOException e) {
            throw new UncheckedIOException("Не вдалося прочитати файл " + file, e);
        }
    }

    public boolean isDownloaded() {
        return localPath != null;
    }

    public Attachment withId(Long newId) {
        return new Attachment(newId, fileName, mimeType, size, partRef, localPath);
    }

    public Attachment withLocalPath(Path path) {
        return new Attachment(id, fileName, mimeType, size, partRef, path);
    }
}
