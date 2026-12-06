package ua.kpi.mailclient.security;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

public class InMemoryCredentialStore implements CredentialStore {
    private final Map<String, String> secrets = new HashMap<>();

    @Override
    public void save(String key, char[] secret) {
        secrets.put(key, new String(secret));
    }

    @Override
    public Optional<char[]> load(String key) {
        return Optional.ofNullable(secrets.get(key)).map(String::toCharArray);
    }

    @Override
    public void delete(String key) {
        secrets.remove(key);
    }

    public boolean contains(String key) {
        return secrets.containsKey(key);
    }
}
