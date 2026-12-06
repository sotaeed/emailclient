-- Параметри автоматичного налаштування поштових провайдерів (таблиця 2.3 записки).
-- Усі з'єднання – через неявний TLS. NULL означає, що провайдер не підтримує протокол.

INSERT INTO provider (domain, name, imap_host, imap_port, pop3_host, pop3_port, smtp_host, smtp_port)
VALUES ('gmail.com', 'Gmail', 'imap.gmail.com', 993, 'pop.gmail.com', 995, 'smtp.gmail.com', 465);

INSERT INTO provider (domain, name, imap_host, imap_port, pop3_host, pop3_port, smtp_host, smtp_port)
VALUES ('googlemail.com', 'Gmail', 'imap.gmail.com', 993, 'pop.gmail.com', 995, 'smtp.gmail.com', 465);

INSERT INTO provider (domain, name, imap_host, imap_port, pop3_host, pop3_port, smtp_host, smtp_port)
VALUES ('ukr.net', 'ukr.net', 'imap.ukr.net', 993, NULL, NULL, 'smtp.ukr.net', 465);

INSERT INTO provider (domain, name, imap_host, imap_port, pop3_host, pop3_port, smtp_host, smtp_port)
VALUES ('i.ua', 'I.UA', NULL, NULL, 'pop3.i.ua', 995, 'smtp.i.ua', 465);
