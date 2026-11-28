package obs.time;

import org.junit.jupiter.api.Test;

import java.time.ZoneId;
import java.time.ZonedDateTime;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OvernightWindowTest {
    private static final ZoneId EASTERN = OvernightWindow.ZONE;

    @Test
    void opensAtFourAndClosesAtSeven() {
        assertFalse(OvernightWindow.isOpen(at(2026, 11, 28, 3, 59)));
        assertTrue(OvernightWindow.isOpen(at(2026, 11, 28, 4, 0)));
        assertTrue(OvernightWindow.isOpen(at(2026, 11, 28, 6, 59)));
        assertFalse(OvernightWindow.isOpen(at(2026, 11, 28, 7, 0)));
    }

    @Test
    void usesEasternTimeDuringDaylightSaving() {
        assertFalse(OvernightWindow.isOpen(at(2026, 7, 15, 3, 59)));
        assertTrue(OvernightWindow.isOpen(at(2026, 7, 15, 4, 0)));
        assertFalse(OvernightWindow.isOpen(at(2026, 7, 15, 7, 0)));
    }

    @Test
    void describesTheNextOpening() {
        assertTrue(OvernightWindow.describe(at(2026, 11, 28, 3, 0)).contains("today"));
        assertTrue(OvernightWindow.describe(at(2026, 11, 28, 4, 30)).contains("closes"));
        assertTrue(OvernightWindow.describe(at(2026, 11, 28, 8, 0)).contains("tomorrow"));
    }

    private static ZonedDateTime at(int year, int month, int day, int hour, int minute) {
        return ZonedDateTime.of(year, month, day, hour, minute, 0, 0, EASTERN);
    }
}
