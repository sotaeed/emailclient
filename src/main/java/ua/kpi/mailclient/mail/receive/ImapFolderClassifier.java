package ua.kpi.mailclient.mail.receive;

import ua.kpi.mailclient.domain.Folder;
import ua.kpi.mailclient.domain.FolderType;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/** Визначає тип папки: спершу за SPECIAL-USE (RFC 6154), потім за назвою. */
public final class ImapFolderClassifier {
    public record RemoteFolder(String fullName, char separator, Set<String> attributes) {
        public RemoteFolder {
            attributes = attributes.stream().map(a -> a.toLowerCase(Locale.ROOT)).collect(Collectors.toUnmodifiableSet());
        }

        boolean has(String attribute) {
            return attributes.contains(attribute.toLowerCase(Locale.ROOT));
        }

        String lastSegment() {
            int i = separator == 0 ? -1 : fullName.lastIndexOf(separator);
            return fullName.substring(i + 1);
        }
    }

    private static final Set<String> SKIPPED = Set.of("\\noselect", "\\nonexistent", "\\all", "\\flagged", "\\important");

    private static final Set<String> SENT_NAMES = Set.of("sent", "sent items", "sent mail", "sent messages",
            "надіслані", "відправлені", "отправленные");
    private static final Set<String> DRAFT_NAMES = Set.of("drafts", "draft", "чернетки", "черновики");
    private static final Set<String> TRASH_NAMES = Set.of("trash", "deleted", "deleted items", "deleted messages",
            "bin", "кошик", "видалені", "корзина", "удаленные");
    private static final Set<String> JUNK_NAMES = Set.of("spam", "junk", "junk e-mail", "спам");

    public static final String INBOX = "INBOX";

    private ImapFolderClassifier() {
    }

    public static List<Folder> classify(long accountId, List<RemoteFolder> remote) {
        List<RemoteFolder> selectable = remote.stream()
                .filter(f -> f.attributes().stream().noneMatch(SKIPPED::contains))
                .toList();

        EnumSet<FolderType> assigned = EnumSet.noneOf(FolderType.class);
        FolderType[] types = new FolderType[selectable.size()];
        for (int i = 0; i < selectable.size(); i++) {
            RemoteFolder f = selectable.get(i);
            FolderType t = f.fullName().equalsIgnoreCase("INBOX") ? FolderType.INBOX : bySpecialUse(f);
            if (t != null && assigned.add(t)) {
                types[i] = t;
            }
        }
        for (int i = 0; i < selectable.size(); i++) {
            if (types[i] == null) {
                FolderType t = byName(selectable.get(i));
                if (t != null && assigned.add(t)) {
                    types[i] = t;
                }
            }
        }

        List<Folder> result = new ArrayList<>(selectable.size());
        for (int i = 0; i < selectable.size(); i++) {
            RemoteFolder f = selectable.get(i);
            FolderType type = types[i] == null ? FolderType.CUSTOM : types[i];
            // INBOX нечутливий до регістру (RFC 3501)
            String serverName = type == FolderType.INBOX ? INBOX : f.fullName();
            result.add(new Folder(null, accountId, serverName, displayName(f, type), type, null));
        }
        return result;
    }

    private static FolderType bySpecialUse(RemoteFolder f) {
        if (f.has("\\Sent")) {
            return FolderType.SENT;
        }
        if (f.has("\\Drafts")) {
            return FolderType.DRAFTS;
        }
        if (f.has("\\Trash")) {
            return FolderType.TRASH;
        }
        return null;
    }

    private static FolderType byName(RemoteFolder f) {
        String name = f.lastSegment().toLowerCase(Locale.ROOT);
        if (SENT_NAMES.contains(name)) {
            return FolderType.SENT;
        }
        if (DRAFT_NAMES.contains(name)) {
            return FolderType.DRAFTS;
        }
        if (TRASH_NAMES.contains(name)) {
            return FolderType.TRASH;
        }
        return null;
    }

    static String displayName(RemoteFolder f, FolderType type) {
        switch (type) {
            case INBOX: return "Вхідні";
            case SENT: return "Надіслані";
            case DRAFTS: return "Чернетки";
            case TRASH: return "Видалені";
            default: break;
        }
        if (f.has("\\Junk") || JUNK_NAMES.contains(f.lastSegment().toLowerCase(Locale.ROOT))) {
            return "Спам";
        }
        if (f.has("\\Archive")) {
            return "Архів";
        }
        String name = f.fullName();
        for (String prefix : List.of("[Gmail]", "[Google Mail]")) {
            if (f.separator() != 0 && name.startsWith(prefix + f.separator())) {
                name = name.substring(prefix.length() + 1);
            }
        }
        return f.separator() == 0 ? name : name.replace(String.valueOf(f.separator()), " / ");
    }
}
