# EmailClient

Курсовий проєкт з дисципліни «Технології розроблення програмного забезпечення»:
настільний E-mail клієнт з підтримкою IMAP, POP3 і SMTP, поштових папок, категорій,
важливості листів, чернеток і вкладень.

## Технології

- Java 21, JavaFX 21
- SQLite + sqlite-jdbc
- SLF4J + Logback
- JUnit 5
- Maven
- 
## Де зберігаються дані

| Що | Windows |
|---|---|
| База даних | `%APPDATA%\EmailClient\mail.db` |
| Вкладення | `%APPDATA%\EmailClient\attachments\` |
| Журнал | `%APPDATA%\EmailClient\logs\emailclient.log` |

## Структура проєкту

| Пакет | Вміст |
|---|---|
| `ua.kpi.mailclient.ui` | контролери JavaFX і діалоги |
| `ua.kpi.mailclient.service` | сервіси сценаріїв використання |
| `ua.kpi.mailclient.domain` | класи предметної області, `MessageBuilder` |
| `ua.kpi.mailclient.domain.search` | інтерпретатор пошукових запитів |
| `ua.kpi.mailclient.mail.receive` | отримання пошти (IMAP, POP3) |
| `ua.kpi.mailclient.mail.send` | надсилання пошти (SMTP) і декоратори |
| `ua.kpi.mailclient.storage` | `Database`, міграції схеми, репозиторії |
| `ua.kpi.mailclient.security` | сховище паролів (Windows Credential Manager) |
| `ua.kpi.mailclient.autoconfig` | автоматичне налаштування провайдерів |
| `src/main/resources/db` | SQL-скрипти схеми бази даних |
