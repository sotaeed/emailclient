package ua.kpi.mailclient.domain;

public enum Importance {
    LOW(0), NORMAL(1), HIGH(2);

    private final int code;

    Importance(int code) {
        this.code = code;
    }

    public int code() {
        return code;
    }

    public static Importance fromCode(int code) {
        for (Importance i : values()) {
            if (i.code == code) {
                return i;
            }
        }
        throw new IllegalArgumentException("Невідомий код важливості: " + code);
    }
}
