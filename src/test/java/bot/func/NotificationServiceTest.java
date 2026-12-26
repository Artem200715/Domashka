package bot.func;

import bot.db.Chat;
import bot.db.Homework;
import bot.db.Notification;
import bot.db.NotificationKind;
import bot.db.Subject;
import bot.db.User;
import bot.db.repository.HomeworkRepository;
import bot.db.repository.NotificationRepository;
import bot.db.repository.NotificationSnapshot;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NotificationServiceTest {

    private static final ZoneId ZONE = ZoneId.of("Europe/Moscow");
    private static final LocalTime NOTIFICATION_TIME = LocalTime.of(16, 0);

    private final NotificationRepository notificationRepository = mock(NotificationRepository.class);
    private final HomeworkRepository homeworkRepository = mock(HomeworkRepository.class);
    private final NotificationService service =
            new NotificationService(notificationRepository, homeworkRepository);
    private final List<NotificationSnapshot> stored = new ArrayList<>();
    private long nextId = 100;
    private int updates;
    private int deletes;

    @BeforeEach
    void useInMemoryNotificationStore() {
        when(notificationRepository.findSnapshotsByHomeworkIds(anyCollection())).thenAnswer(invocation -> {
            Collection<Long> ids = invocation.getArgument(0);
            return stored.stream().filter(snapshot -> ids.contains(snapshot.getHomeworkId())).toList();
        });
        when(notificationRepository.save(any(Notification.class))).thenAnswer(invocation -> {
            Notification notification = invocation.getArgument(0);
            notification.setId(nextId++);
            stored.add(new NotificationSnapshot(notification.getId(), notification.getHomework().getId(),
                    notification.getKind(), notification.getScheduledAt(), notification.getSentAt()));
            return notification;
        });
        when(notificationRepository.updateScheduledAtIfUnsent(anyLong(), any(Instant.class)))
                .thenAnswer(invocation -> {
                    long id = invocation.getArgument(0);
                    Instant scheduledAt = invocation.getArgument(1);
                    for (int index = 0; index < stored.size(); index++) {
                        NotificationSnapshot snapshot = stored.get(index);
                        if (snapshot.getId() != id) continue;
                        if (snapshot.getSentAt() != null) return 0;
                        stored.set(index, new NotificationSnapshot(snapshot.getId(), snapshot.getHomeworkId(),
                                snapshot.getKind(), scheduledAt, null));
                        updates++;
                        return 1;
                    }
                    return 0;
                });
        when(notificationRepository.deleteUnsentById(anyLong())).thenAnswer(invocation -> {
            long id = invocation.getArgument(0);
            NotificationSnapshot snapshot = stored.stream()
                    .filter(candidate -> candidate.getId() == id)
                    .findFirst()
                    .orElse(null);
            if (snapshot == null || snapshot.getSentAt() != null) return 0;
            stored.remove(snapshot);
            deletes++;
            return 1;
        });
        clearInvocations(notificationRepository);
    }

    @Test
    void calculatesSameAdvanceDueDayAndExpiryAsBefore() {
        Instant now = Instant.parse("2026-01-10T08:00:00Z");
        Homework homework = homework(1L, LocalDate.of(2026, 1, 15), LocalTime.of(18, 0));

        Map<NotificationKind, Instant> schedule = NotificationService.calculateSchedule(
                homework, ZoneId.of("UTC"), true, LocalTime.of(16, 0), List.of(1, 3), now);

        Map<NotificationKind, Instant> expected = new EnumMap<>(NotificationKind.class);
        expected.put(NotificationKind.DAY_BEFORE, Instant.parse("2026-01-14T16:00:00Z"));
        expected.put(NotificationKind.DAY_BEFORE_3, Instant.parse("2026-01-12T16:00:00Z"));
        expected.put(NotificationKind.DUE_DAY, Instant.parse("2026-01-15T16:00:00Z"));
        expected.put(NotificationKind.EXPIRED, Instant.parse("2026-01-15T18:00:00Z"));
        assertEquals(expected, schedule);
    }

    @Test
    void expiryReplacesCoincidingDueDayReminder() {
        Instant now = Instant.parse("2026-01-10T08:00:00Z");
        Homework homework = homework(1L, LocalDate.of(2026, 1, 15), LocalTime.of(16, 0));

        Map<NotificationKind, Instant> schedule = NotificationService.calculateSchedule(
                homework, ZoneId.of("UTC"), true, LocalTime.of(16, 0), List.of(), now);

        assertEquals(Map.of(NotificationKind.EXPIRED, Instant.parse("2026-01-15T16:00:00Z")), schedule);
    }

    @Test
    void morningFallbackReplacesDueDayWhenAdvanceReminderAlreadyPassed() {
        Instant now = Instant.parse("2026-01-15T06:00:00Z");
        Homework homework = homework(1L, LocalDate.of(2026, 1, 15), LocalTime.of(20, 0));

        Map<NotificationKind, Instant> schedule = NotificationService.calculateSchedule(
                homework, ZoneId.of("UTC"), true, LocalTime.of(16, 0), List.of(1), now);

        Map<NotificationKind, Instant> expected = new EnumMap<>(NotificationKind.class);
        expected.put(NotificationKind.MORNING_FALLBACK, Instant.parse("2026-01-15T07:00:00Z"));
        expected.put(NotificationKind.EXPIRED, Instant.parse("2026-01-15T20:00:00Z"));
        assertEquals(expected, schedule);
    }

    @Test
    void usesImmediateFallbackWhenMorningDoesNotFitBeforeDeadline() {
        Instant now = Instant.parse("2026-01-15T06:00:00Z");
        Homework homework = homework(1L, LocalDate.of(2026, 1, 15), LocalTime.of(6, 30));

        Map<NotificationKind, Instant> schedule = NotificationService.calculateSchedule(
                homework, ZoneId.of("UTC"), true, LocalTime.of(16, 0), List.of(1), now);

        Map<NotificationKind, Instant> expected = new EnumMap<>(NotificationKind.class);
        expected.put(NotificationKind.MORNING_FALLBACK, Instant.parse("2026-01-15T06:00:01Z"));
        expected.put(NotificationKind.EXPIRED, Instant.parse("2026-01-15T06:30:00Z"));
        assertEquals(expected, schedule);
    }

    @Test
    void dateOnlyHomeworkExpiresNextDayAtEight() {
        Instant now = Instant.parse("2026-01-10T08:00:00Z");
        Homework homework = homework(1L, LocalDate.of(2026, 1, 15), null);

        Map<NotificationKind, Instant> schedule = NotificationService.calculateSchedule(
                homework, ZoneId.of("UTC"), true, LocalTime.of(16, 0), List.of(), now);

        Map<NotificationKind, Instant> expected = new EnumMap<>(NotificationKind.class);
        expected.put(NotificationKind.DUE_DAY, Instant.parse("2026-01-15T16:00:00Z"));
        expected.put(NotificationKind.EXPIRED, Instant.parse("2026-01-16T08:00:00Z"));
        assertEquals(expected, schedule);
    }

    @Test
    void disabledOrIncompleteSettingsHaveNoDesiredSchedule() {
        Instant now = Instant.parse("2026-01-10T08:00:00Z");
        Homework withDate = homework(1L, LocalDate.of(2026, 1, 15), null);
        Homework withoutDate = homework(2L, null, null);

        assertTrue(NotificationService.calculateSchedule(
                withDate, ZoneId.of("UTC"), false, LocalTime.of(16, 0), List.of(1), now).isEmpty());
        assertTrue(NotificationService.calculateSchedule(
                withoutDate, ZoneId.of("UTC"), true, LocalTime.of(16, 0), List.of(1), now).isEmpty());
        assertTrue(NotificationService.calculateSchedule(
                withDate, ZoneId.of("UTC"), true, null, List.of(1), now).isEmpty());
    }

    @Test
    void unchangedDesiredScheduleDoesNotWrite() {
        Homework homework = homework(1L, LocalDate.now(ZONE).plusDays(10), LocalTime.of(12, 0));
        List<Integer> reminderDays = List.of(1, 3);
        Map<NotificationKind, Instant> desired = fillStoreWithDesired(homework, reminderDays);
        List<NotificationSnapshot> before = List.copyOf(stored);

        service.recalculate(homework, ZONE, true, NOTIFICATION_TIME, reminderDays);

        assertFalse(desired.isEmpty());
        assertEquals(before, stored);
        verify(notificationRepository, times(1)).findSnapshotsByHomeworkIds(List.of(1L));
        verify(notificationRepository, never()).save(any(Notification.class));
        verify(notificationRepository, never()).updateScheduledAtIfUnsent(anyLong(), any(Instant.class));
        verify(notificationRepository, never()).deleteUnsentById(anyLong());
        verify(notificationRepository, never()).findByHomeworkAndKind(any(Homework.class), any(NotificationKind.class));
    }

    @Test
    void removesStaleUnsentNotification() {
        Homework homework = homework(1L, LocalDate.now(ZONE).plusDays(10), LocalTime.of(12, 0));
        List<Integer> reminderDays = List.of(1);
        fillStoreWithDesired(homework, reminderDays);
        NotificationSnapshot stale = new NotificationSnapshot(nextId++, 1L, NotificationKind.DAY_BEFORE_2,
                Instant.now().plusSeconds(86_400), null);
        stored.add(stale);

        service.recalculate(homework, ZONE, true, NOTIFICATION_TIME, reminderDays);

        assertFalse(stored.contains(stale));
        verify(notificationRepository).deleteUnsentById(stale.getId());
        verify(notificationRepository, never()).save(any(Notification.class));
        verify(notificationRepository, never()).updateScheduledAtIfUnsent(anyLong(), any(Instant.class));
        verify(notificationRepository, never()).findByHomeworkAndKind(any(Homework.class), any(NotificationKind.class));
    }

    @Test
    void rewritesOnlyChangedUnsentSchedule() {
        Homework homework = homework(1L, LocalDate.now(ZONE).plusDays(10), LocalTime.of(12, 0));
        List<Integer> reminderDays = List.of(1);
        Map<NotificationKind, Instant> desired = fillStoreWithDesired(homework, reminderDays);
        int changedIndex = -1;
        for (int index = 0; index < stored.size(); index++) {
            if (stored.get(index).getKind() == NotificationKind.DAY_BEFORE) {
                changedIndex = index;
                break;
            }
        }
        assertTrue(changedIndex >= 0);
        NotificationSnapshot original = stored.get(changedIndex);
        stored.set(changedIndex, new NotificationSnapshot(original.getId(), 1L, original.getKind(),
                original.getScheduledAt().minusSeconds(3600), null));
        clearInvocations(notificationRepository);

        service.recalculate(homework, ZONE, true, NOTIFICATION_TIME, reminderDays);

        assertEquals(original.getScheduledAt(), stored.get(changedIndex).getScheduledAt());
        assertNull(stored.get(changedIndex).getSentAt());
        verify(notificationRepository, times(1)).updateScheduledAtIfUnsent(
                original.getId(), desired.get(NotificationKind.DAY_BEFORE));
        verify(notificationRepository, never()).save(any(Notification.class));
        verify(notificationRepository, never()).deleteUnsentById(anyLong());
    }

    @Test
    void doesNotTouchSentNotifications() {
        Homework homework = homework(1L, LocalDate.now(ZONE).plusDays(10), LocalTime.of(12, 0));
        List<Integer> reminderDays = List.of(1);
        Map<NotificationKind, Instant> desired = NotificationService.calculateSchedule(
                homework, ZONE, true, NOTIFICATION_TIME, reminderDays, Instant.now());
        Instant sentAt = Instant.parse("2026-01-01T00:00:00Z");
        for (Map.Entry<NotificationKind, Instant> entry : desired.entrySet()) {
            boolean sent = entry.getKey() == NotificationKind.DAY_BEFORE;
            stored.add(new NotificationSnapshot(nextId++, 1L, entry.getKey(),
                    sent ? entry.getValue().minusSeconds(3600) : entry.getValue(),
                    sent ? sentAt : null));
        }
        stored.add(new NotificationSnapshot(nextId++, 1L, NotificationKind.DAY_BEFORE_2,
                Instant.now().plusSeconds(86_400), sentAt));
        List<NotificationSnapshot> before = List.copyOf(stored);

        service.recalculate(homework, ZONE, true, NOTIFICATION_TIME, reminderDays);

        assertEquals(before, stored);
        verify(notificationRepository, never()).save(any(Notification.class));
        verify(notificationRepository, never()).updateScheduledAtIfUnsent(anyLong(), any(Instant.class));
        verify(notificationRepository, never()).deleteUnsentById(anyLong());
    }

    @Test
    void repeatedRecalculationKeepsSameRows() {
        Homework homework = homework(1L, LocalDate.now(ZONE).plusDays(10), LocalTime.of(12, 0));
        List<Integer> reminderDays = List.of(1, 3);

        service.recalculate(homework, ZONE, true, NOTIFICATION_TIME, reminderDays);
        List<NotificationSnapshot> afterFirst = List.copyOf(stored);
        assertEquals(NotificationService.calculateSchedule(homework, ZONE, true, NOTIFICATION_TIME,
                reminderDays, Instant.now()).size(), afterFirst.size());
        clearInvocations(notificationRepository);

        service.recalculate(homework, ZONE, true, NOTIFICATION_TIME, reminderDays);

        assertEquals(afterFirst, stored);
        verify(notificationRepository, times(1)).findSnapshotsByHomeworkIds(List.of(1L));
        verify(notificationRepository, never()).save(any(Notification.class));
        verify(notificationRepository, never()).updateScheduledAtIfUnsent(anyLong(), any(Instant.class));
        verify(notificationRepository, never()).deleteUnsentById(anyLong());
    }

    @Test
    void reschedulePersonalLoadsAllHomeworksInOneQuery() {
        User user = new User();
        user.setTimezone(ZONE.getId());
        user.setReminderDaysMask(1);
        Homework first = homework(1L, LocalDate.now(ZONE).plusDays(10), LocalTime.of(12, 0));
        Homework second = homework(2L, LocalDate.now(ZONE).plusDays(11), LocalTime.of(12, 0));
        when(homeworkRepository.findAllPersonal(user)).thenReturn(List.of(first, second));

        service.reschedulePersonal(user);

        verify(notificationRepository, times(1)).findSnapshotsByHomeworkIds(List.of(1L, 2L));
        verify(notificationRepository, never()).findByHomeworkAndKind(any(Homework.class), any(NotificationKind.class));
        assertTrue(stored.stream().anyMatch(snapshot -> snapshot.getHomeworkId() == 1L));
        assertTrue(stored.stream().anyMatch(snapshot -> snapshot.getHomeworkId() == 2L));
    }

    @Test
    void rescheduleAllUsesOneBatchQueryAndEachSpaceSettings() {
        User user = new User();
        user.setTimezone(ZONE.getId());
        user.setNotificationTime(LocalTime.of(10, 0));
        user.setReminderDaysMask(1);
        Chat chat = new Chat();
        chat.setTimezone(ZONE.getId());
        chat.setNotificationTime(LocalTime.of(18, 0));
        chat.setReminderDaysMask(1);
        Subject personalSubject = new Subject();
        personalSubject.setUser(user);
        Subject groupSubject = new Subject();
        groupSubject.setChat(chat);
        Homework personal = homework(1L, LocalDate.now(ZONE).plusDays(10), LocalTime.of(12, 0));
        personal.setSubject(personalSubject);
        Homework group = homework(2L, LocalDate.now(ZONE).plusDays(10), LocalTime.of(12, 0));
        group.setSubject(groupSubject);
        when(homeworkRepository.findAllWithSubjectSpace()).thenReturn(List.of(personal, group));

        service.rescheduleAll();

        verify(notificationRepository, times(1)).findSnapshotsByHomeworkIds(List.of(1L, 2L));
        verify(notificationRepository, never()).findByHomeworkAndKind(any(Homework.class), any(NotificationKind.class));
        assertTrue(stored.stream().anyMatch(snapshot -> snapshot.getHomeworkId() == 1L
                && snapshot.getKind() == NotificationKind.DUE_DAY));
        assertFalse(stored.stream().anyMatch(snapshot -> snapshot.getHomeworkId() == 2L
                && snapshot.getKind() == NotificationKind.DUE_DAY));
    }

    private Map<NotificationKind, Instant> fillStoreWithDesired(Homework homework, List<Integer> reminderDays) {
        Map<NotificationKind, Instant> desired = NotificationService.calculateSchedule(
                homework, ZONE, true, NOTIFICATION_TIME, reminderDays, Instant.now());
        for (Map.Entry<NotificationKind, Instant> entry : desired.entrySet()) {
            stored.add(new NotificationSnapshot(nextId++, homework.getId(),
                    entry.getKey(), entry.getValue(), null));
        }
        return desired;
    }

    private static Homework homework(Long id, LocalDate dueDate, LocalTime dueTime) {
        Homework homework = new Homework();
        homework.setId(id);
        homework.setDueDate(dueDate);
        homework.setDueTime(dueTime);
        return homework;
    }
}
