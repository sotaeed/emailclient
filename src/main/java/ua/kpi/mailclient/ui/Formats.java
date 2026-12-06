package ua.kpi.mailclient.ui;

import ua.kpi.mailclient.domain.Address;
import ua.kpi.mailclient.domain.Attachment;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

public final class Formats {
    private static final Locale UK = Locale.forLanguageTag("uk-UA");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DAY_MONTH = DateTimeFormatter.ofPattern("d MMM", UK);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final DateTimeFormatter FULL = DateTimeFormatter.ofPattern("d MMMM yyyy, HH:mm", UK);

    private Formats() {
    }

    public static String listDate(Instant instant, ZoneId zone, LocalDate today) {
        if (instant == null) {
            return "";
        }
        ZonedDateTime t = instant.atZone(zone);
        if (t.toLocalDate().equals(today)) {
            return TIME.format(t);
        }
        if (t.getYear() == today.getYear()) {
            return DAY_MONTH.format(t);
        }
        return DATE.format(t);
    }

    public static String listDate(Instant instant) {
        ZoneId zone = ZoneId.systemDefault();
        return listDate(instant, zone, LocalDate.now(zone));
    }

    public static String fullDate(Instant instant) {
        return instant == null ? "" : FULL.format(instant.atZone(ZoneId.systemDefault()));
    }

    public static String size(long bytes) {
        if (bytes < 1024) {
            return bytes + " Б";
        }
        if (bytes < 1024 * 1024) {
            return Math.round(bytes / 1024.0) + " КБ";
        }
        return String.format(UK, "%.1f МБ", bytes / (1024.0 * 1024.0));
    }

    public static String plural(long n, String one, String few, String many) {
        long mod100 = Math.abs(n) % 100;
        long mod10 = mod100 % 10;
        if (mod100 >= 11 && mod100 <= 14) {
            return many;
        }
        if (mod10 == 1) {
            return one;
        }
        if (mod10 >= 2 && mod10 <= 4) {
            return few;
        }
        return many;
    }

    public static String addresses(List<Address> list) {
        return list.stream().map(Address::toString).collect(Collectors.joining(", "));
    }

    public static String attachments(List<Attachment> list) {
        return list.stream().map(a -> a.fileName() + " (" + size(a.size()) + ")").collect(Collectors.joining(", "));
    }
}
