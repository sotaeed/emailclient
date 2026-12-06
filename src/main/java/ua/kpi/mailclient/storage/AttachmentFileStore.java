package ua.kpi.mailclient.storage;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public class AttachmentFileStore {
    private static final int MAX_NAME_LENGTH = 120;

    private final Path root;

    public AttachmentFileStore(Path root) {
        this.root = root;
    }

    public Path root() {
        return root;
    }

    public Path save(long folderId, String serverUid, String fileName, InputStream data) throws IOException {
        Path dir = root.resolve(Long.toString(folderId)).resolve(hash(serverUid));
        Files.createDirectories(dir);
        Path target = uniqueName(dir, safeFileName(fileName));
        Files.copy(data, target, StandardCopyOption.REPLACE_EXISTING);
        return target;
    }

    static String safeFileName(String name) {
        if (name == null) {
            return "attachment";
        }
        String s = name.replace('\\', '/');
        s = s.substring(s.lastIndexOf('/') + 1);
        s = s.replaceAll("[:*?\"<>|\\p{Cntrl}]", "_").strip();
        while (s.endsWith(".") || s.endsWith(" ")) {
            s = s.substring(0, s.length() - 1);
        }
        if (s.isEmpty() || s.matches("(?i)(con|prn|aux|nul|com\\d|lpt\\d)(\\..*)?")) {
            s = "attachment" + (s.isEmpty() ? "" : "_" + s);
        }
        if (s.length() > MAX_NAME_LENGTH) {
            int dot = s.lastIndexOf('.');
            String ext = dot > 0 && s.length() - dot <= 10 ? s.substring(dot) : "";
            s = s.substring(0, MAX_NAME_LENGTH - ext.length()) + ext;
        }
        return s;
    }

    private static Path uniqueName(Path dir, String name) {
        Path candidate = dir.resolve(name);
        if (!Files.exists(candidate)) {
            return candidate;
        }
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 1; ; i++) {
            candidate = dir.resolve(base + " (" + i + ")" + ext);
            if (!Files.exists(candidate)) {
                return candidate;
            }
        }
    }

    static String hash(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 8);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
