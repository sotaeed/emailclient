package ua.kpi.mailclient.service;

import ua.kpi.mailclient.domain.Account;
import ua.kpi.mailclient.mail.MailException;

import java.util.List;

public record AccountSyncResult(Account account, int added, int postponed, List<String> warnings, MailException error) {
    public AccountSyncResult {
        warnings = List.copyOf(warnings);
    }

    public boolean isOk() {
        return error == null && warnings.isEmpty();
    }
}
