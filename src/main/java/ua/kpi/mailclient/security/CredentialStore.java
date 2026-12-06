package ua.kpi.mailclient.security;

import java.util.Optional;

/** Сховище паролів (у Windows – Credential Manager). */
public interface CredentialStore {
    void save(String key, char[] secret);

    Optional<char[]> load(String key);

    void delete(String key);
}
