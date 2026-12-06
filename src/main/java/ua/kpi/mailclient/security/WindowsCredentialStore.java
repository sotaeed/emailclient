package ua.kpi.mailclient.security;

import com.github.javakeyring.Keyring;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Optional;

public class WindowsCredentialStore implements CredentialStore {
    private static final Logger log = LoggerFactory.getLogger(WindowsCredentialStore.class);
    static final String SERVICE = "EmailClient";

    private Keyring keyring;

    private synchronized Keyring keyring() {
        if (keyring == null) {
            try {
                keyring = Keyring.create();
            } catch (Exception e) {
                throw new CredentialStoreException("Сховище паролів операційної системи недоступне", e);
            }
        }
        return keyring;
    }

    @Override
    public synchronized void save(String key, char[] secret) {
        try {
            keyring().setPassword(SERVICE, key, new String(secret));
            log.info("Пароль облікового запису {} збережено у сховищі ОС", key);
        } catch (CredentialStoreException e) {
            throw e;
        } catch (Exception e) {
            throw new CredentialStoreException("Не вдалося зберегти пароль у сховищі ОС", e);
        }
    }

    @Override
    public synchronized Optional<char[]> load(String key) {
        try {
            String value = keyring().getPassword(SERVICE, key);
            return value == null ? Optional.empty() : Optional.of(value.toCharArray());
        } catch (CredentialStoreException e) {
            throw e;
        } catch (Exception e) {
            // бібліотека повідомляє про відсутній запис винятком PasswordAccessException
            return Optional.empty();
        }
    }

    @Override
    public synchronized void delete(String key) {
        try {
            keyring().deletePassword(SERVICE, key);
            log.info("Пароль облікового запису {} видалено зі сховища ОС", key);
        } catch (CredentialStoreException e) {
            throw e;
        } catch (Exception e) {
            log.debug("Пароль {} у сховищі ОС не знайдено", key);
        }
    }
}
