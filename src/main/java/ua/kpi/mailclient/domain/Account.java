package ua.kpi.mailclient.domain;

import java.util.Objects;

public record Account(Long id, Long providerId, String email, String displayName,
                      ServerSettings incoming, ServerSettings outgoing, String credentialKey) {
    public Account {
        if (!Address.isValidEmail(email)) {
            throw new IllegalArgumentException("Некоректна адреса електронної пошти: " + email);
        }
        email = email.strip();
        displayName = displayName == null ? "" : displayName.strip();
        Objects.requireNonNull(incoming, "incoming");
        Objects.requireNonNull(outgoing, "outgoing");
        if (incoming.protocol() == Protocol.SMTP) {
            throw new IllegalArgumentException("Для отримання пошти потрібен протокол IMAP або POP3");
        }
        if (outgoing.protocol() != Protocol.SMTP) {
            throw new IllegalArgumentException("Для надсилання пошти потрібен протокол SMTP");
        }
        Objects.requireNonNull(credentialKey, "credentialKey");
    }

    public Account withId(long newId) {
        return new Account(newId, providerId, email, displayName, incoming, outgoing, credentialKey);
    }

    public Address address() {
        return new Address(email, displayName);
    }

    @Override
    public String toString() {
        return email;
    }
}
