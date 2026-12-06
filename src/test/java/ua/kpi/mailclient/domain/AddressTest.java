package ua.kpi.mailclient.domain;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AddressTest {
    @Test
    void parsesNameAndEmail() {
        Address a = Address.parse("Іван Петренко <ivan@ukr.net>");
        assertEquals("ivan@ukr.net", a.email());
        assertEquals("Іван Петренко", a.name());
        assertEquals("Іван Петренко <ivan@ukr.net>", a.toString());
    }

    @Test
    void parsesListWithQuotedComma() {
        List<Address> list = Address.parseList("\"Петренко, Іван\" <ivan@ukr.net>; olena@gmail.com, ");
        assertEquals(2, list.size());
        assertEquals("Петренко, Іван", list.get(0).name());
        assertEquals("olena@gmail.com", list.get(1).email());
    }

    @Test
    void rejectsInvalidEmail() {
        assertThrows(IllegalArgumentException.class, () -> Address.parse("ivan@"));
        assertThrows(IllegalArgumentException.class, () -> Address.parse("без адреси"));
    }

    @Test
    void comparesEmailIgnoringCase() {
        assertTrue(Address.of("Ivan@Ukr.net").sameEmail("ivan@ukr.NET"));
    }
}
