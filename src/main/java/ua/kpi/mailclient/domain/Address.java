package ua.kpi.mailclient.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public record Address(String email, String name) {
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s<>,;\"]+@[^@\\s<>,;\"]+\\.[^@\\s<>,;\"]+$");
    private static final Pattern NAMED = Pattern.compile("^(.*?)<([^<>]+)>$");

    public Address {
        email = email == null ? "" : email.strip();
        name = name == null ? "" : name.strip();
        if (!isValidEmail(email)) {
            throw new IllegalArgumentException("Некоректна адреса електронної пошти: " + email);
        }
    }

    public static Address of(String email) {
        return new Address(email, "");
    }

    public static boolean isValidEmail(String text) {
        return text != null && EMAIL.matcher(text.strip()).matches();
    }

    public static Address parse(String text) {
        String s = text == null ? "" : text.strip();
        Matcher m = NAMED.matcher(s);
        if (m.matches()) {
            String name = m.group(1).strip();
            if (name.length() >= 2 && name.startsWith("\"") && name.endsWith("\"")) {
                name = name.substring(1, name.length() - 1);
            }
            return new Address(m.group(2), name);
        }
        return of(s);
    }

    public static List<Address> parseList(String text) {
        List<Address> result = new ArrayList<>();
        if (text == null) {
            return result;
        }
        StringBuilder current = new StringBuilder();
        boolean quoted = false;
        for (char ch : text.toCharArray()) {
            if (ch == '"') {
                quoted = !quoted;
            }
            if (!quoted && (ch == ',' || ch == ';')) {
                addIfNotBlank(result, current);
                current.setLength(0);
            } else {
                current.append(ch);
            }
        }
        addIfNotBlank(result, current);
        return result;
    }

    private static void addIfNotBlank(List<Address> result, StringBuilder part) {
        if (!part.toString().isBlank()) {
            result.add(parse(part.toString()));
        }
    }

    public String display() {
        return name.isEmpty() ? email : name;
    }

    public boolean sameEmail(String other) {
        return other != null && email.toLowerCase(Locale.ROOT).equals(other.strip().toLowerCase(Locale.ROOT));
    }

    @Override
    public String toString() {
        return name.isEmpty() ? email : name + " <" + email + ">";
    }
}
