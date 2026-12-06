package ua.kpi.mailclient.domain;

import java.time.Instant;
import java.util.Optional;

public record PendingOperation(Long id, long messageId, OperationType type, String payload, Instant createdAt, int attempts) {
    public static PendingOperation of(long messageId, OperationType type, String payload) {
        return new PendingOperation(null, messageId, type, payload, Instant.now(), 0);
    }

    public PendingOperation withId(long newId) {
        return new PendingOperation(newId, messageId, type, payload, createdAt, attempts);
    }

    public record MoveSource(long folderId, String serverUid) {
        String format() {
            return folderId + ":" + serverUid;
        }
    }

    public static PendingOperation move(long messageId, MoveSource source) {
        return of(messageId, OperationType.MOVE, source.format());
    }

    public Optional<MoveSource> moveSource() {
        if (type != OperationType.MOVE || payload == null) {
            return Optional.empty();
        }
        int i = payload.indexOf(':');
        if (i <= 0 || i == payload.length() - 1) {
            return Optional.empty();
        }
        try {
            return Optional.of(new MoveSource(Long.parseLong(payload.substring(0, i)), payload.substring(i + 1)));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }
}
