package ua.kpi.mailclient.domain;

import java.util.Objects;

public record ServerSettings(Protocol protocol, String host, int port) {
    public ServerSettings {
        Objects.requireNonNull(protocol, "protocol");
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("Не вказано адресу сервера");
        }
        host = host.strip();
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("Некоректний порт: " + port);
        }
    }

    @Override
    public String toString() {
        return protocol + " " + host + ":" + port;
    }
}
