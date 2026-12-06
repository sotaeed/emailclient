package ua.kpi.mailclient.mail.receive;

import ua.kpi.mailclient.domain.Folder;

public record SyncResult(Folder folder, int added, int removed, int pushed, int postponed) {
}
