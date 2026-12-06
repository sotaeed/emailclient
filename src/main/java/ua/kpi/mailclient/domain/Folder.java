package ua.kpi.mailclient.domain;

import java.util.Objects;

public record Folder(Long id, long accountId, String serverName, String displayName, FolderType type, Long uidValidity) {
    public static final String LOCAL_PREFIX = "local:";

    public Folder {
        Objects.requireNonNull(serverName, "serverName");
        Objects.requireNonNull(type, "type");
        displayName = displayName == null || displayName.isBlank() ? serverName : displayName.strip();
    }

    public Folder withId(long newId) {
        return new Folder(newId, accountId, serverName, displayName, type, uidValidity);
    }

    public boolean isLocal() {
        return serverName.startsWith(LOCAL_PREFIX);
    }

    @Override
    public String toString() {
        return displayName;
    }
}
