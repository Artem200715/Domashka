package bot.func;

import org.junit.jupiter.api.Test;

import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class NotificationTimeParserTest {

    @Test
    void acceptsCommonTimeFormats() {
        assertEquals(LocalTime.of(9, 0), NotificationTimeParser.parse("9"));
        assertEquals(LocalTime.of(9, 0), NotificationTimeParser.parse("09"));
        assertEquals(LocalTime.of(9, 30), NotificationTimeParser.parse("9:30"));
        assertEquals(LocalTime.of(18, 0), NotificationTimeParser.parse("18.00"));
        assertEquals(LocalTime.of(18, 0), NotificationTimeParser.parse("18-00"));
        assertEquals(LocalTime.of(18, 0), NotificationTimeParser.parse("18 00"));
        assertEquals(LocalTime.of(18, 0), NotificationTimeParser.parse("18ч"));
        assertEquals(LocalTime.of(18, 30), NotificationTimeParser.parse("в 18:30"));
        assertEquals(LocalTime.of(9, 30), NotificationTimeParser.parse("к 9.30"));
        assertEquals(LocalTime.of(0, 0), NotificationTimeParser.parse(" 0:00 "));
        assertEquals(LocalTime.of(23, 59), NotificationTimeParser.parse("23:59"));
    }

    @Test
    void rejectsInvalidTime() {
        List<String> invalid = List.of("", " ", "24:00", "9:60", "25", "abc", "18:", "18::00", "-1:00", "9 30 15");
        for (String value : invalid) {
            assertThrows(IllegalArgumentException.class, () -> NotificationTimeParser.parse(value), value);
        }
    }
}
