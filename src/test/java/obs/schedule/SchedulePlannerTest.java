package obs.schedule;

import obs.time.OvernightWindow;
import org.junit.jupiter.api.Test;

import java.time.ZonedDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SchedulePlannerTest {
    @Test
    void overnightStartsOncePerWindow() {
        ZonedDateTime atFour = ZonedDateTime.of(2026, 11, 28, 4, 5, 0, 0, OvernightWindow.ZONE);
        assertTrue(SchedulePlanner.overnightDue(atFour, null, false));
        assertFalse(SchedulePlanner.overnightDue(atFour, atFour.minusMinutes(1), false));
        assertFalse(SchedulePlanner.overnightDue(atFour.minusHours(2), null, false));
        ZonedDateTime yesterday = atFour.minusDays(1);
        assertTrue(SchedulePlanner.overnightDue(atFour, yesterday, false));
        assertFalse(SchedulePlanner.overnightDue(atFour, null, true));
    }

    @Test
    void automaticWaitsForGraceAndInterval() {
        ZonedDateTime now = ZonedDateTime.of(2026, 11, 28, 12, 0, 0, 0, OvernightWindow.ZONE);
        assertFalse(SchedulePlanner.automaticDue(now, now.plusSeconds(45), null, 60, false));
        assertTrue(SchedulePlanner.automaticDue(now, now.minusSeconds(1), null, 60, false));
        assertFalse(SchedulePlanner.automaticDue(now, now.minusHours(1), now.minusMinutes(10), 60, false));
        assertTrue(SchedulePlanner.automaticDue(now, now.minusHours(2), now.minusMinutes(61), 60, false));
    }

    @Test
    void pollsAtElevenFiftyNineAndThree() {
        ZonedDateTime morning = at(2026, 11, 28, 11, 59);
        ZonedDateTime justBefore = at(2026, 11, 28, 11, 58);
        ZonedDateTime afternoon = at(2026, 11, 28, 15, 0);
        assertNull(SchedulePlanner.pollSlot(justBefore, null, null, false));
        assertEquals("11:59 AM", SchedulePlanner.pollSlot(morning, null, null, false));
        assertNull(SchedulePlanner.pollSlot(morning, morning, null, false));
        assertEquals("3:00 PM", SchedulePlanner.pollSlot(afternoon, null, null, false));
        assertNull(SchedulePlanner.pollSlot(afternoon, null, afternoon, false));
        assertNull(SchedulePlanner.pollSlot(morning, null, null, true));
        assertEquals(morning, SchedulePlanner.nextPoll(justBefore, null, null));
        assertEquals(afternoon, SchedulePlanner.nextPoll(at(2026, 11, 28, 12, 30), morning, null));
        assertTrue(SchedulePlanner.describePoll(justBefore, morning).contains("11:59 AM"));
    }

    private static ZonedDateTime at(int year, int month, int day, int hour, int minute) {
        return ZonedDateTime.of(year, month, day, hour, minute, 0, 0, OvernightWindow.ZONE);
    }
}
