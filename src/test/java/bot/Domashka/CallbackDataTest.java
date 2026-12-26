package bot.Domashka;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CallbackDataTest {

    private static final List<String> NONE_ACTIONS = List.of(
            "MENU", "ADD", "ADD_SUBJECT", "ADD_SUBJECT_ONLY", "SAVE_PENDING", "SET_DUE_TODAY", "SET_DUE_TOMORROW",
            "NO_DUE", "EDIT_PENDING", "EDIT_PENDING_DEADLINE", "EDIT_PENDING_SUBJECT",
            "CANCEL_PENDING", "TODAY", "TOMORROW", "WEEK", "DOM",
            "SUBJECTS", "SETTINGS", "TOGGLE_NOTIFICATIONS", "EDIT_TIMEZONE", "EDIT_NOTIFICATION_TIME",
            "MULTIPLE_REMINDERS", "ALL_REMINDER_DAYS",
            "ADMIN_PANEL", "ADMIN_BROADCAST", "ADMIN_DISABLE_NOTIFICATIONS", "ADMIN_SEND_ALL_HOMEWORKS",
            "COMPLETED", "ALL_COMPLETED"
    );
    private static final List<String> SUBJECT_ID_ACTIONS = List.of(
            "SELECT_SUBJECT", "OPEN_SUBJECT", "RENAME_SUBJECT", "DELETE_SUBJECT", "OPEN_COMPLETED_SUBJECT"
    );
    private static final List<String> HOMEWORK_ID_ACTIONS = List.of(
            "TOGGLE_DONE"
    );
    private static final List<String> PAGE_ACTIONS = List.of(
            "SUBJECTS_PAGE", "SUBJECTS_LIST_PAGE", "COMPLETED_SUBJECTS_PAGE"
    );
    private static final List<String> DAY_ACTIONS = List.of("SET_REMINDER_DAYS");

    @Test
    void enumContainsExactlyTheSpecifiedActionsAndPayloadTypes() {
        Map<CallbackAction.PayloadType, List<String>> expected = Map.of(
                CallbackAction.PayloadType.NONE, NONE_ACTIONS,
                CallbackAction.PayloadType.SUBJECT_ID, SUBJECT_ID_ACTIONS,
                CallbackAction.PayloadType.HOMEWORK_ID, HOMEWORK_ID_ACTIONS,
                CallbackAction.PayloadType.PAGE_NUMBER, PAGE_ACTIONS,
                CallbackAction.PayloadType.DAY_NUMBER, DAY_ACTIONS,
                CallbackAction.PayloadType.TIMEZONE, List.of("SET_TIMEZONE")
        );

        int expectedCount = expected.values().stream().mapToInt(List::size).sum();
        assertEquals(expectedCount, CallbackAction.values().length);
        for (CallbackAction action : CallbackAction.values()) {
            assertTrue(
                    expected.get(action.getPayloadType()).contains(action.name()),
                    action.name()
            );
        }
        assertEquals(
                EnumSet.allOf(CallbackAction.PayloadType.class),
                EnumSet.copyOf(expected.keySet())
        );
    }

    @Test
    void noneActionsRoundtripWithoutPayload() {
        for (CallbackAction action : actionsOf(CallbackAction.PayloadType.NONE)) {
            String encoded = action.name().toLowerCase();
            CallbackData data = CallbackData.of(action);

            assertAll(action.name(),
                    () -> assertEquals(encoded, data.encode()),
                    () -> assertNull(data.getPayload()),
                    () -> assertEquals(action, data.getAction()),
                    () -> assertEquals(data, CallbackData.parse(encoded).orElseThrow()),
                    () -> assertTrue(encoded.getBytes(StandardCharsets.UTF_8).length <= 64)
            );
        }
    }

    @Test
    void subjectIdPayloadRoundtrips() {
        for (CallbackAction action : actionsOf(CallbackAction.PayloadType.SUBJECT_ID)) {
            CallbackData data = CallbackData.of(action, 42L);
            String encoded = action.name().toLowerCase() + ":42";
            CallbackData parsed = CallbackData.parse(encoded).orElseThrow();

            assertAll(action.name(),
                    () -> assertEquals(encoded, data.encode()),
                    () -> assertEquals("42", data.getPayload()),
                    () -> assertEquals(42L, data.longPayload()),
                    () -> assertEquals(data, parsed),
                    () -> assertEquals(42L, parsed.longPayload()),
                    () -> assertEquals(data, CallbackData.parse(data.encode()).orElseThrow())
            );
        }
    }

    @Test
    void homeworkIdPayloadRoundtrips() {
        for (CallbackAction action : actionsOf(CallbackAction.PayloadType.HOMEWORK_ID)) {
            CallbackData data = CallbackData.of(action, Long.MAX_VALUE);
            String encoded = action.name().toLowerCase() + ":" + Long.MAX_VALUE;

            assertAll(action.name(),
                    () -> assertEquals(encoded, data.encode()),
                    () -> assertEquals(Long.MAX_VALUE, data.longPayload()),
                    () -> assertEquals(data, CallbackData.parse(encoded).orElseThrow()),
                    () -> assertEquals(1L, CallbackData.of(action, 1L).longPayload())
            );
        }
    }

    @Test
    void stringFactoryAcceptsCanonicalId() {
        CallbackData data = CallbackData.of(CallbackAction.SELECT_SUBJECT, "123");

        assertEquals("select_subject:123", data.encode());
        assertEquals(123L, data.longPayload());
        assertEquals(data, CallbackData.parse(data.encode()).orElseThrow());
    }

    @Test
    void timezonePayloadRoundtrips() {
        for (String zone : List.of("Europe/Moscow", "Asia/Yekaterinburg", "America/Argentina/Buenos_Aires", "UTC")) {
            CallbackData data = CallbackData.of(CallbackAction.SET_TIMEZONE, zone);
            String encoded = "set_timezone:" + zone;

            assertAll(zone,
                    () -> assertEquals(encoded, data.encode()),
                    () -> assertEquals(zone, data.getPayload()),
                    () -> assertEquals(data, CallbackData.parse(encoded).orElseThrow()),
                    () -> assertEquals(data, CallbackData.parse(data.encode()).orElseThrow())
            );
        }
    }

    @Test
    void reminderDaysPayloadAcceptsOnlyOneToSix() {
        for (long day = 1; day <= 6; day++) {
            CallbackData data = CallbackData.of(CallbackAction.SET_REMINDER_DAYS, day);
            assertEquals("set_reminder_days:" + day, data.encode());
            assertEquals(day, data.longPayload());
            assertEquals(data, CallbackData.parse(data.encode()).orElseThrow());
        }
        for (String invalid : List.of("0", "7", "-1", "01", "abc")) {
            assertThrows(IllegalArgumentException.class,
                    () -> CallbackData.of(CallbackAction.SET_REMINDER_DAYS, invalid));
            assertTrue(CallbackData.parse("set_reminder_days:" + invalid).isEmpty());
        }
    }

    @Test
    void rejectsPayloadForNoneActions() {
        assertThrows(IllegalArgumentException.class, () -> CallbackData.of(CallbackAction.MENU, "1"));
        assertThrows(IllegalArgumentException.class, () -> CallbackData.of(CallbackAction.MENU, (String) null));
        assertThrows(IllegalArgumentException.class, () -> CallbackData.of(CallbackAction.MENU, 1L));
        assertThrows(IllegalArgumentException.class, () -> new CallbackData(CallbackAction.MENU, "1"));
    }

    @Test
    void rejectsMissingPayloadForActionsThatRequireIt() {
        assertThrows(IllegalArgumentException.class, () -> CallbackData.of(CallbackAction.SELECT_SUBJECT));
        assertThrows(IllegalArgumentException.class, () -> CallbackData.of(CallbackAction.TOGGLE_DONE));
        assertThrows(IllegalArgumentException.class, () -> CallbackData.of(CallbackAction.SET_TIMEZONE));
        assertThrows(IllegalArgumentException.class, () -> new CallbackData(CallbackAction.SELECT_SUBJECT, null));
        assertThrows(IllegalArgumentException.class, () -> new CallbackData(CallbackAction.SET_TIMEZONE, null));
    }

    @Test
    void rejectsNullAction() {
        assertThrows(IllegalArgumentException.class, () -> CallbackData.of(null));
        assertThrows(IllegalArgumentException.class, () -> CallbackData.of(null, 1L));
        assertThrows(IllegalArgumentException.class, () -> CallbackData.of(null, "Europe/Moscow"));
        assertThrows(IllegalArgumentException.class, () -> new CallbackData(null, null));
    }

    @Test
    void rejectsInvalidLongIds() {
        for (CallbackAction action : idActions()) {
            assertAll(action.name(),
                    () -> assertThrows(IllegalArgumentException.class, () -> CallbackData.of(action, 0L)),
                    () -> assertThrows(IllegalArgumentException.class, () -> CallbackData.of(action, -1L)),
                    () -> assertThrows(IllegalArgumentException.class, () -> CallbackData.of(action, Long.MIN_VALUE))
            );
        }
    }

    @Test
    void rejectsNonIdActionsInLongFactory() {
        assertThrows(IllegalArgumentException.class, () -> CallbackData.of(CallbackAction.MENU, 1L));
        assertThrows(IllegalArgumentException.class, () -> CallbackData.of(CallbackAction.SET_TIMEZONE, 1L));
    }

    @Test
    void rejectsInvalidStringIds() {
        List<String> invalidIds = List.of(
                "", " ", "0", "-1", "+1", "01", "1.0", "1e3", "abc", " 1", "1 ",
                "9223372036854775808", "1:2", "١"
        );
        for (CallbackAction action : idActions()) {
            for (String value : invalidIds) {
                assertThrows(
                        IllegalArgumentException.class,
                        () -> CallbackData.of(action, value),
                        action.name() + " / " + value
                );
                assertTrue(
                        CallbackData.parse(action.name().toLowerCase() + ":" + value).isEmpty(),
                        action.name() + " / " + value
                );
            }
        }
    }

    @Test
    void rejectsInvalidTimezones() {
        List<String> invalidZones = List.of(
                "", " ", "Europe/Moscow ", " Europe/Moscow", "europe/moscow", "Europe/Unknown",
                "Mars/Olympus", "UTC+3", "GMT+3", "Z", "Europe%2FMoscow", "Europe/Moscow:extra"
        );
        for (String zone : invalidZones) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> CallbackData.of(CallbackAction.SET_TIMEZONE, zone),
                    '"' + zone + '"'
            );
            assertTrue(
                    CallbackData.parse("set_timezone:" + zone).isEmpty(),
                    '"' + zone + '"'
            );
        }
        assertThrows(IllegalArgumentException.class, () -> CallbackData.of(CallbackAction.SET_TIMEZONE, (String) null));
    }

    @Test
    void rejectsMalformedEncodedValues() {
        List<String> invalid = List.of(
                "", " ", "menu ", " menu", "MENU", "menu:", "menu:1", "menu:42",
                "unknown", "select_subject", "select_subject:", "select_subject:0",
                "select_subject:-5", "select_subject:abc", "select_subject:01",
                "select_subject:1:2", "select_subject:42 ", "select_subject:42\n",
                "edit_homework", "toggle_done:", "set_timezone", "set_timezone:",
                "set_timezone:Europe/Moscow:extra", "set_timezone:Europe%2FMoscow",
                "set_timezone:europe/moscow", "set_timezone: Europe/Moscow",
                "add:extra", "start", "/menu", "menu:0"
        );
        for (String encoded : invalid) {
            assertTrue(CallbackData.parse(encoded).isEmpty(), '"' + encoded + '"');
        }
        assertTrue(CallbackData.parse(null).isEmpty());
    }

    @Test
    void rejectsTooLongValues() {
        String tooLongZone = "x".repeat(100);
        assertThrows(
                IllegalArgumentException.class,
                () -> CallbackData.of(CallbackAction.SET_TIMEZONE, tooLongZone)
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> new CallbackData(CallbackAction.SET_TIMEZONE, tooLongZone)
        );

        String encodedOver64Ascii = "set_timezone:" + "x".repeat(64);
        assertTrue(encodedOver64Ascii.getBytes(StandardCharsets.UTF_8).length > CallbackData.MAX_ENCODED_BYTES);
        assertTrue(CallbackData.parse(encodedOver64Ascii).isEmpty());

        String multiByteOver64 = "set_timezone:" + "Я".repeat(30);
        assertTrue(multiByteOver64.length() < CallbackData.MAX_ENCODED_BYTES);
        assertTrue(multiByteOver64.getBytes(StandardCharsets.UTF_8).length > CallbackData.MAX_ENCODED_BYTES);
        assertTrue(CallbackData.parse(multiByteOver64).isEmpty());

        assertTrue(CallbackData.parse("x".repeat(65)).isEmpty());
        assertTrue(CallbackData.parse("x".repeat(1000)).isEmpty());
    }

    @Test
    void longPayloadIsOnlyAvailableForIdActions() {
        assertThrows(IllegalStateException.class, () -> CallbackData.of(CallbackAction.MENU).longPayload());
        assertThrows(
                IllegalStateException.class,
                () -> CallbackData.of(CallbackAction.SET_TIMEZONE, "Europe/Moscow").longPayload()
        );
    }

    private static List<CallbackAction> actionsOf(CallbackAction.PayloadType type) {
        return EnumSet.allOf(CallbackAction.class).stream()
                .filter(action -> action.getPayloadType() == type)
                .toList();
    }

    private static List<CallbackAction> idActions() {
        return List.of(
                CallbackAction.SELECT_SUBJECT,
                CallbackAction.OPEN_SUBJECT,
                CallbackAction.RENAME_SUBJECT,
                CallbackAction.DELETE_SUBJECT,
                CallbackAction.OPEN_COMPLETED_SUBJECT,
                CallbackAction.TOGGLE_DONE,
                CallbackAction.SUBJECTS_PAGE,
                CallbackAction.SUBJECTS_LIST_PAGE,
                CallbackAction.COMPLETED_SUBJECTS_PAGE,
                CallbackAction.SET_REMINDER_DAYS
        );
    }
}
