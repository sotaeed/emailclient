-- Схема бази даних, версія 1. Дати – мілісекунди від 1970-01-01 UTC.

-- Довідник параметрів серверів поштових провайдерів для автоматичного налаштування
CREATE TABLE provider (
    id         INTEGER PRIMARY KEY,
    domain     TEXT    NOT NULL UNIQUE COLLATE NOCASE,
    name       TEXT    NOT NULL,
    imap_host  TEXT,
    imap_port  INTEGER CHECK (imap_port BETWEEN 1 AND 65535),
    pop3_host  TEXT,
    pop3_port  INTEGER CHECK (pop3_port BETWEEN 1 AND 65535),
    smtp_host  TEXT    NOT NULL,
    smtp_port  INTEGER NOT NULL CHECK (smtp_port BETWEEN 1 AND 65535)
);

-- Поштові облікові записи. Пароль тут не зберігається: credential_key – ключ запису
-- у Windows Credential Manager.
CREATE TABLE account (
    id             INTEGER PRIMARY KEY,
    provider_id    INTEGER REFERENCES provider (id) ON DELETE SET NULL,
    email          TEXT    NOT NULL UNIQUE COLLATE NOCASE,
    display_name   TEXT    NOT NULL DEFAULT '',
    in_protocol    TEXT    NOT NULL CHECK (in_protocol IN ('IMAP', 'POP3')),
    in_host        TEXT    NOT NULL,
    in_port        INTEGER NOT NULL CHECK (in_port BETWEEN 1 AND 65535),
    smtp_host      TEXT    NOT NULL,
    smtp_port      INTEGER NOT NULL CHECK (smtp_port BETWEEN 1 AND 65535),
    credential_key TEXT    NOT NULL UNIQUE
);

-- Категорії користувача в межах облікового запису
CREATE TABLE category (
    id         INTEGER PRIMARY KEY,
    account_id INTEGER NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    name       TEXT    NOT NULL,
    color      TEXT    NOT NULL DEFAULT '#808080',
    UNIQUE (account_id, name)
);

-- Поштові папки. uid_validity – значення UIDVALIDITY папки IMAP-сервера.
CREATE TABLE folder (
    id           INTEGER PRIMARY KEY,
    account_id   INTEGER NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    server_name  TEXT    NOT NULL,
    display_name TEXT    NOT NULL,
    type         TEXT    NOT NULL CHECK (type IN ('INBOX', 'SENT', 'DRAFTS', 'TRASH', 'CUSTOM')),
    uid_validity INTEGER,
    UNIQUE (account_id, server_name)
);

-- Повідомлення. server_uid – UID листа (IMAP) або ідентифікатор UIDL (POP3);
-- для чернеток і вихідних листів він порожній (NULL).
-- search_text – тема, ім'я та адреса відправника в нижньому регістрі для пошуку кирилицею.
CREATE TABLE message (
    id          INTEGER PRIMARY KEY,
    folder_id   INTEGER NOT NULL REFERENCES folder (id) ON DELETE CASCADE,
    server_uid  TEXT,
    message_id  TEXT,
    in_reply_to TEXT,
    subject     TEXT    NOT NULL DEFAULT '',
    body_text   TEXT,
    body_html   TEXT,
    search_text TEXT    NOT NULL DEFAULT '',
    sent_at     INTEGER,
    state       TEXT    NOT NULL CHECK (state IN ('RECEIVED', 'DRAFT', 'OUTBOX', 'SENT')),
    importance  INTEGER NOT NULL DEFAULT 1 CHECK (importance IN (0, 1, 2)),
    is_read     INTEGER NOT NULL DEFAULT 0 CHECK (is_read IN (0, 1)),
    body_loaded INTEGER NOT NULL DEFAULT 0 CHECK (body_loaded IN (0, 1)),
    sync_state  TEXT    NOT NULL DEFAULT 'SYNCED' CHECK (sync_state IN ('SYNCED', 'PENDING')),
    UNIQUE (folder_id, server_uid)
);

-- Виведення листів папки, впорядкованих за датою
CREATE INDEX idx_message_folder_date ON message (folder_id, sent_at DESC);

-- Унікальні поштові адреси учасників листування
CREATE TABLE address (
    id    INTEGER PRIMARY KEY,
    email TEXT NOT NULL UNIQUE COLLATE NOCASE,
    name  TEXT NOT NULL DEFAULT ''
);

-- Зв'язок листа з адресами та роль учасника
CREATE TABLE participant (
    message_id INTEGER NOT NULL REFERENCES message (id) ON DELETE CASCADE,
    address_id INTEGER NOT NULL REFERENCES address (id),
    role       TEXT    NOT NULL CHECK (role IN ('FROM', 'TO', 'CC', 'BCC')),
    PRIMARY KEY (message_id, address_id, role)
);

-- Вкладення. part_ref – посилання на частину листа на сервері; local_path – шлях до
-- локальної копії файлу (NULL, поки вкладення не завантажене).
CREATE TABLE attachment (
    id         INTEGER PRIMARY KEY,
    message_id INTEGER NOT NULL REFERENCES message (id) ON DELETE CASCADE,
    file_name  TEXT    NOT NULL,
    mime_type  TEXT    NOT NULL DEFAULT 'application/octet-stream',
    size       INTEGER NOT NULL DEFAULT 0,
    part_ref   TEXT,
    local_path TEXT
);

-- Зв'язок «багато до багатьох» між листами й категоріями
CREATE TABLE message_category (
    message_id  INTEGER NOT NULL REFERENCES message (id) ON DELETE CASCADE,
    category_id INTEGER NOT NULL REFERENCES category (id) ON DELETE CASCADE,
    PRIMARY KEY (message_id, category_id)
);

-- Операції, виконані локально, але ще не підтверджені сервером
CREATE TABLE pending_operation (
    id         INTEGER PRIMARY KEY,
    message_id INTEGER NOT NULL REFERENCES message (id) ON DELETE CASCADE,
    op_type    TEXT    NOT NULL CHECK (op_type IN ('MARK_READ', 'MARK_UNREAD', 'MOVE', 'DELETE')),
    payload    TEXT,
    created_at INTEGER NOT NULL,
    attempts   INTEGER NOT NULL DEFAULT 0
);
