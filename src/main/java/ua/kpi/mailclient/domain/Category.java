package ua.kpi.mailclient.domain;

import java.util.regex.Pattern;

public record Category(Long id, long accountId, String name, String color) {
    private static final Pattern COLOR = Pattern.compile("^#[0-9A-Fa-f]{6}$");
    public static final String DEFAULT_COLOR = "#808080";

    public Category {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Назва категорії не може бути порожньою");
        }
        name = name.strip();
        color = color == null || !COLOR.matcher(color).matches() ? DEFAULT_COLOR : color;
    }

    public Category withId(long newId) {
        return new Category(newId, accountId, name, color);
    }

    @Override
    public String toString() {
        return name;
    }
}
