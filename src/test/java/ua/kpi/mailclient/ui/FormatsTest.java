package ua.kpi.mailclient.ui;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FormatsTest {
    private static final ZoneId KYIV = ZoneId.of("Europe/Kyiv");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 4);

    @Test
    void listDateDependsOnHowOldTheMessageIs() {
        assertEquals("10:30", Formats.listDate(ZonedDateTime.of(2026, 12, 4, 10, 30, 0, 0, KYIV).toInstant(), KYIV, TODAY));
        assertEquals("01.09.2025", Formats.listDate(ZonedDateTime.of(2025, 9, 1, 8, 0, 0, 0, KYIV).toInstant(), KYIV, TODAY));
        String thisYear = Formats.listDate(ZonedDateTime.of(2026, 3, 8, 9, 0, 0, 0, KYIV).toInstant(), KYIV, TODAY);
        assertEquals(true, thisYear.startsWith("8 "));
        assertEquals("", Formats.listDate(null, KYIV, TODAY));
    }

    @Test
    void sizesAreHumanReadable() {
        assertEquals("850 Б", Formats.size(850));
        assertEquals("120 КБ", Formats.size(120 * 1024));
        assertEquals("2,3 МБ", Formats.size((long) (2.3 * 1024 * 1024)));
    }

    @Test
    void ukrainianPluralForms() {
        String[] forms = {"лист", "листи", "листів"};
        assertEquals("лист", Formats.plural(1, forms[0], forms[1], forms[2]));
        assertEquals("листи", Formats.plural(3, forms[0], forms[1], forms[2]));
        assertEquals("листів", Formats.plural(5, forms[0], forms[1], forms[2]));
        assertEquals("листів", Formats.plural(11, forms[0], forms[1], forms[2]));
        assertEquals("листів", Formats.plural(14, forms[0], forms[1], forms[2]));
        assertEquals("лист", Formats.plural(21, forms[0], forms[1], forms[2]));
        assertEquals("листи", Formats.plural(102, forms[0], forms[1], forms[2]));
        assertEquals("листів", Formats.plural(0, forms[0], forms[1], forms[2]));
    }
}
