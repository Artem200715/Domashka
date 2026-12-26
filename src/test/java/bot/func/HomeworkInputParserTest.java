package bot.func;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HomeworkInputParserTest {

    private static final ZoneId MSK = ZoneId.of("Europe/Moscow");

    @Test
    void parsesQuickAddFromExample() {
        LocalDate today = LocalDate.now(MSK);
        LocalDate expected = LocalDate.of(today.getYear(), 12, 26);
        if (expected.isBefore(today)) expected = expected.plusYears(1);

        HomeworkInputParser.QuickAdd result =
                HomeworkInputParser.parseQuickAdd("/add русский язык\nдомашкаааа\n26-12", MSK).orElseThrow();

        assertEquals("русский язык", result.subjectName());
        assertEquals("домашкаааа", result.description());
        assertEquals(expected, result.dueDate());
        assertNull(result.dueTime());
        assertFalse(result.dueDate().isBefore(today));
    }

    @Test
    void parsesQuickAddWithTime() {
        LocalDate today = LocalDate.now(MSK);

        HomeworkInputParser.QuickAdd result = HomeworkInputParser.parseQuickAdd(
                "/add алгебра\nномер 5\nзавтра 18:30", MSK).orElseThrow();

        assertEquals(today.plusDays(1), result.dueDate());
        assertEquals(LocalTime.of(18, 30), result.dueTime());
    }

    @Test
    void quickAddSupportsBotMentionAndCrlf() {
        LocalDate today = LocalDate.now(MSK);

        HomeworkInputParser.QuickAdd result = HomeworkInputParser.parseQuickAdd(
                "/add@DomashkaBot   русский   язык\r\nдомашка\r\nзавтра", MSK).orElseThrow();

        assertEquals("русский   язык", result.subjectName());
        assertEquals("домашка", result.description());
        assertEquals(today.plusDays(1), result.dueDate());
    }

    @Test
    void quickAddKeepsMultilineDescription() {
        LocalDate today = LocalDate.now(MSK);

        HomeworkInputParser.QuickAdd result = HomeworkInputParser.parseQuickAdd(
                "/add литература\nпрочитать главу 1\nнаписать сочинение\nзавтра", MSK).orElseThrow();

        assertEquals("литература", result.subjectName());
        assertEquals("прочитать главу 1\nнаписать сочинение", result.description());
        assertEquals(today.plusDays(1), result.dueDate());
    }

    @Test
    void quickAddUsesExistingDateFormats() {
        LocalDate today = LocalDate.now(MSK);

        assertEquals(today.with(TemporalAdjusters.next(java.time.DayOfWeek.FRIDAY)),
                parseDue("/add алгебра\nномер 5\nпятница"));
        assertEquals(LocalDate.of(2099, 12, 25),
                parseDue("/add алгебра\nномер 5\n25.12.2099"));
        assertEquals(LocalDate.of(2099, 12, 25),
                parseDue("/add алгебра\nномер 5\n25-12-2099"));
        assertNull(parseDue("/add алгебра\nномер 5\nбез срока"));
    }

    @Test
    void parsesTimeInDifferentFormatsAfterDate() {
        assertEquals(LocalTime.of(18, 0), parseTime("завтра 18:00"));
        assertEquals(LocalTime.of(18, 0), parseTime("завтра 18.00"));
        assertEquals(LocalTime.of(18, 0), parseTime("завтра 18-00"));
        assertEquals(LocalTime.of(18, 0), parseTime("завтра 18"));
        assertEquals(LocalTime.of(9, 5), parseTime("завтра 9:05"));
        assertEquals(LocalTime.of(23, 59), parseTime("завтра в 23:59"));
        assertEquals(LocalTime.of(7, 30), parseTime("завтра к 7.30"));
        assertEquals(LocalTime.of(14, 0), parseTime("завтра, 14:00"));
        assertEquals(LocalTime.of(16, 45), parseTime("25.12.2099 16:45"));
        assertEquals(LocalTime.of(8, 15), parseTime("26-12-2099 8-15"));

        HomeworkInputParser.QuickAdd result = HomeworkInputParser.parseQuickAdd(
                "/add русский язык\nдомашкаааа\n26-12-2099 18:00", MSK).orElseThrow();
        assertEquals(26, result.dueDate().getDayOfMonth());
        assertEquals(12, result.dueDate().getMonthValue());
        assertEquals(LocalTime.of(18, 0), result.dueTime());
    }

    @Test
    void rejectsTimeWithoutDateOrInvalidTime() {
        assertThrows(IllegalArgumentException.class, () -> parseTime("18:00"));
        assertThrows(IllegalArgumentException.class, () -> parseTime("без срока 18:00"));
        assertThrows(IllegalArgumentException.class, () -> parseTime("завтра 24:00"));
        assertThrows(IllegalArgumentException.class, () -> parseTime("завтра 18:60"));
        assertThrows(IllegalArgumentException.class, () -> parseTime("завтра 18:5"));
    }

    @Test
    void parsesStandaloneDeadlineForWizardStep() {
        LocalDate today = LocalDate.now(MSK);

        HomeworkInputParser.Deadline deadline = HomeworkInputParser.parseDeadline("завтра 18:00", MSK);
        assertEquals(today.plusDays(1), deadline.dueDate());
        assertEquals(LocalTime.of(18, 0), deadline.dueTime());

        HomeworkInputParser.Deadline none = HomeworkInputParser.parseDeadline("без срока", MSK);
        assertNull(none.dueDate());
        assertNull(none.dueTime());
    }

    @Test
    void parsesPoslezavtra() {
        LocalDate today = LocalDate.now(MSK);

        assertEquals(today.plusDays(2), parseDue("/add алгебра\nномер 5\nпослезавтра"));
        assertEquals(today.plusDays(2), parseDue("/add алгебра\nномер 5\nПосле завтра"));

        HomeworkInputParser.Deadline deadline = HomeworkInputParser.parseDeadline("послезавтра 18:00", MSK);
        assertEquals(today.plusDays(2), deadline.dueDate());
        assertEquals(LocalTime.of(18, 0), deadline.dueTime());
    }

    @Test
    void returnsEmptyForPlainAddWithoutSubject() {
        assertTrue(HomeworkInputParser.parseQuickAdd("/add", MSK).isEmpty());
        assertTrue(HomeworkInputParser.parseQuickAdd("/add   ", MSK).isEmpty());
        assertTrue(HomeworkInputParser.parseQuickAdd("/add@DomashkaBot", MSK).isEmpty());
        assertTrue(HomeworkInputParser.parseQuickAdd(null, MSK).isEmpty());
        assertTrue(HomeworkInputParser.parseQuickAdd("   ", MSK).isEmpty());
    }

    @Test
    void rejectsIncompleteQuickAdd() {
        assertThrows(IllegalArgumentException.class,
                () -> HomeworkInputParser.parseQuickAdd("/add русский язык", MSK));
        assertThrows(IllegalArgumentException.class,
                () -> HomeworkInputParser.parseQuickAdd("/add русский язык\nдомашка", MSK));
        assertThrows(IllegalArgumentException.class,
                () -> HomeworkInputParser.parseQuickAdd("/add русский язык\n\n26-12", MSK));
        assertThrows(IllegalArgumentException.class,
                () -> HomeworkInputParser.parseQuickAdd("/add русский язык\nдомашка\nне дата", MSK));
        assertThrows(IllegalArgumentException.class,
                () -> HomeworkInputParser.parseQuickAdd("/add " + "я".repeat(101) + "\nдомашка\n26-12", MSK));
    }

    private static LocalDate parseDue(String message) {
        return HomeworkInputParser.parseQuickAdd(message, MSK).orElseThrow().dueDate();
    }

    private static LocalTime parseTime(String deadline) {
        return HomeworkInputParser.parseQuickAdd("/add алгебра\nномер 5\n" + deadline, MSK).orElseThrow().dueTime();
    }
}
