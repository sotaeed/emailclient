package ua.kpi.mailclient.mail.receive;

import org.junit.jupiter.api.Test;
import ua.kpi.mailclient.domain.Folder;
import ua.kpi.mailclient.domain.FolderType;
import ua.kpi.mailclient.mail.receive.ImapFolderClassifier.RemoteFolder;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ImapFolderClassifierTest {
    private static RemoteFolder f(String name, String... attributes) {
        return new RemoteFolder(name, '/', Set.of(attributes));
    }

    private static Map<String, Folder> byServerName(List<Folder> folders) {
        return folders.stream().collect(Collectors.toMap(Folder::serverName, x -> x));
    }

    @Test
    void gmailFoldersAreRecognisedBySpecialUseAndVirtualOnesSkipped() {
        List<Folder> result = ImapFolderClassifier.classify(7, List.of(
                f("INBOX", "\\HasNoChildren"),
                f("[Gmail]", "\\HasChildren", "\\Noselect"),
                f("[Gmail]/All Mail", "\\All", "\\HasNoChildren"),
                f("[Gmail]/Drafts", "\\Drafts", "\\HasNoChildren"),
                f("[Gmail]/Important", "\\Important", "\\HasNoChildren"),
                f("[Gmail]/Sent Mail", "\\Sent", "\\HasNoChildren"),
                f("[Gmail]/Spam", "\\Junk", "\\HasNoChildren"),
                f("[Gmail]/Starred", "\\Flagged", "\\HasNoChildren"),
                f("[Gmail]/Trash", "\\Trash", "\\HasNoChildren"),
                f("Робота/Звіти", "\\HasNoChildren")));

        Map<String, Folder> map = byServerName(result);
        assertEquals(6, result.size());
        assertFalse(map.containsKey("[Gmail]"));
        assertFalse(map.containsKey("[Gmail]/All Mail"));
        assertFalse(map.containsKey("[Gmail]/Important"));
        assertFalse(map.containsKey("[Gmail]/Starred"));

        assertEquals(FolderType.INBOX, map.get("INBOX").type());
        assertEquals("Вхідні", map.get("INBOX").displayName());
        assertEquals(FolderType.DRAFTS, map.get("[Gmail]/Drafts").type());
        assertEquals(FolderType.SENT, map.get("[Gmail]/Sent Mail").type());
        assertEquals("Надіслані", map.get("[Gmail]/Sent Mail").displayName());
        assertEquals(FolderType.TRASH, map.get("[Gmail]/Trash").type());
        assertEquals(FolderType.CUSTOM, map.get("[Gmail]/Spam").type());
        assertEquals("Спам", map.get("[Gmail]/Spam").displayName());
        assertEquals("Робота / Звіти", map.get("Робота/Звіти").displayName());
        assertTrue(result.stream().allMatch(x -> x.accountId() == 7 && x.id() == null));
    }

    @Test
    void foldersWithoutSpecialUseAreRecognisedByName() {
        Map<String, Folder> map = byServerName(ImapFolderClassifier.classify(1, List.of(
                f("inbox"), f("Відправлені"), f("Черновики"), f("Корзина"), f("Spam"), f("Archive 2024"))));
        assertEquals(FolderType.INBOX, map.get("INBOX").type());
        assertEquals(FolderType.SENT, map.get("Відправлені").type());
        assertEquals(FolderType.DRAFTS, map.get("Черновики").type());
        assertEquals(FolderType.TRASH, map.get("Корзина").type());
        assertEquals("Спам", map.get("Spam").displayName());
        assertEquals(FolderType.CUSTOM, map.get("Archive 2024").type());
    }

    @Test
    void specialUseWinsOverNameAndTypeIsAssignedOnce() {
        Map<String, Folder> map = byServerName(ImapFolderClassifier.classify(1, List.of(
                f("Sent"), f("Sent Items", "\\Sent"), f("Trash"), f("Deleted"))));
        assertEquals(FolderType.SENT, map.get("Sent Items").type());
        assertEquals(FolderType.CUSTOM, map.get("Sent").type());
        assertEquals("Sent", map.get("Sent").displayName());
        assertEquals(FolderType.TRASH, map.get("Trash").type());
        assertEquals(FolderType.CUSTOM, map.get("Deleted").type());
    }

    @Test
    void inboxNameIsStoredInOneSpelling() {
        List<Folder> result = ImapFolderClassifier.classify(1, List.of(f("Inbox"), f("Inbox/Робота")));
        assertEquals("INBOX", result.get(0).serverName());
        assertEquals(FolderType.INBOX, result.get(0).type());
        assertEquals("Inbox/Робота", result.get(1).serverName());
        assertEquals(FolderType.CUSTOM, result.get(1).type());
    }
}
