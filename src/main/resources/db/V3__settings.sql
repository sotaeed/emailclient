-- V3: параметри програми та довірені відправники (меню «Налаштування → Параметри»)

CREATE TABLE setting (
    key   TEXT PRIMARY KEY,
    value TEXT NOT NULL
);

-- Адреси, для листів від яких зовнішні зображення показуються без запиту
CREATE TABLE trusted_sender (
    email TEXT PRIMARY KEY COLLATE NOCASE
);
