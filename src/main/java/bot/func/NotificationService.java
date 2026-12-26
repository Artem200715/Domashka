package bot.func;

import bot.db.Chat;
import bot.db.Homework;
import bot.db.Notification;
import bot.db.NotificationKind;
import bot.db.Subject;
import bot.db.User;
import bot.db.repository.HomeworkRepository;
import bot.db.repository.NotificationSnapshot;
import bot.db.repository.NotificationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

@Service
public class NotificationService {

    public static final LocalTime DEFAULT_NOTIFICATION_TIME = LocalTime.of(16, 0);
    public static final int DEFAULT_REMINDER_DAYS_BEFORE = 1;
    public static final int MIN_REMINDER_DAYS_BEFORE = 1;
    public static final int MAX_REMINDER_DAYS_BEFORE = 6;
    public static final int UNSET_REMINDER_DAYS_MASK = -1;
    private static final LocalTime DATE_ONLY_EXPIRY_TIME = LocalTime.of(8, 0);
    private static final int ALL_REMINDER_DAYS_MASK =
            (1 << MAX_REMINDER_DAYS_BEFORE) - (1 << (MIN_REMINDER_DAYS_BEFORE - 1));

    private final NotificationRepository notificationRepository;
    private final HomeworkRepository homeworkRepository;

    public NotificationService(NotificationRepository notificationRepository,
                               HomeworkRepository homeworkRepository) {
        this.notificationRepository = notificationRepository;
        this.homeworkRepository = homeworkRepository;
    }

    @Transactional
    public void recalculate(Homework homework, ZoneId zone, boolean notificationsEnabled,
                            LocalTime notificationTime, List<Integer> reminderDays) {
        RescheduleSettings settings = new RescheduleSettings(
                zone, notificationsEnabled, notificationTime, reminderDays);
        reschedule(List.of(homework), ignored -> settings);
    }

    /**
     * Чистый расчёт желаемого расписания. Возвращает пустую карту, если напоминания
     * выключены или у задания нет даты срока либо времени уведомления.
     */
    static Map<NotificationKind, Instant> calculateSchedule(Homework homework, ZoneId zone,
                                                            boolean notificationsEnabled,
                                                            LocalTime notificationTime,
                                                            List<Integer> reminderDays, Instant now) {
        Map<NotificationKind, Instant> schedules = new EnumMap<>(NotificationKind.class);
        if (!notificationsEnabled || homework.getDueDate() == null || notificationTime == null) {
            return schedules;
        }

        LocalDate dueDate = homework.getDueDate();
        LocalTime dueTime = homework.getDueTime();
        boolean hasFutureAdvanceReminder = false;

        if (reminderDays != null) {
            for (Integer daysBefore : reminderDays) {
                if (daysBefore == null
                        || daysBefore < MIN_REMINDER_DAYS_BEFORE
                        || daysBefore > MAX_REMINDER_DAYS_BEFORE) {
                    continue;
                }
                Instant reminderAt = ZonedDateTime.of(
                        dueDate.minusDays(daysBefore), notificationTime, zone).toInstant();
                if (reminderAt.isAfter(now)) {
                    schedules.put(NotificationKind.forLeadDays(daysBefore), reminderAt);
                    hasFutureAdvanceReminder = true;
                }
            }
        }

        // В день сдачи напоминание имеет смысл, только если выбранное время
        // ещё не прошло раньше срока самого задания.
        boolean dueDayStillUseful = dueTime == null || !dueTime.isBefore(notificationTime);
        Instant dueDayAt = ZonedDateTime.of(dueDate, notificationTime, zone).toInstant();
        if (dueDayStillUseful && dueDayAt.isAfter(now)) {
            schedules.put(NotificationKind.DUE_DAY, dueDayAt);
        }

        boolean hasSelectedAdvanceDays = reminderDays != null && !reminderDays.isEmpty();
        if (!hasFutureAdvanceReminder) {
            Instant morningFallback = nextMorningAtSeven(now, zone);
            Instant deadlineAt = ZonedDateTime.of(
                    dueDate, dueTime == null ? LocalTime.of(23, 59) : dueTime, zone).toInstant();
            boolean morningFallbackIsUseful = morningFallback.isAfter(now) && !morningFallback.isAfter(deadlineAt);
            if (hasSelectedAdvanceDays && morningFallbackIsUseful) {
                schedules.put(NotificationKind.MORNING_FALLBACK, morningFallback);
                // Если обычные напоминания уже прошли, утреннее запасное заменяет
                // стандартное напоминание в день сдачи, чтобы не дублировать его.
                schedules.remove(NotificationKind.DUE_DAY);
            } else if (!schedules.containsKey(NotificationKind.DUE_DAY) && deadlineAt.isAfter(now)) {
                // До срока ещё есть время. Если утро не подходит, напомним сразу,
                // чтобы задание вообще не осталось без уведомления.
                schedules.put(NotificationKind.MORNING_FALLBACK,
                        morningFallbackIsUseful ? morningFallback : now.plusSeconds(1));
            }
        }

        Instant expiryAt = dueTime == null
                ? ZonedDateTime.of(dueDate.plusDays(1), DATE_ONLY_EXPIRY_TIME, zone).toInstant()
                : ZonedDateTime.of(dueDate, dueTime, zone).toInstant();
        if (expiryAt.isAfter(now)) {
            schedules.values().removeIf(expiryAt::equals);
            schedules.put(NotificationKind.EXPIRED, expiryAt);
        }

        return schedules;
    }

    @Transactional
    public void reschedulePersonal(User user) {
        ZoneId zone = ZoneId.of(user.getTimezone());
        List<Integer> reminderDays = selectedReminderDays(
                user.getReminderDaysMask(), user.getReminderDaysBefore());
        RescheduleSettings settings = new RescheduleSettings(
                zone, user.isNotificationsEnabled(), user.getNotificationTime(), reminderDays);
        reschedule(homeworkRepository.findAllPersonal(user), ignored -> settings);
    }

    @Transactional
    public void rescheduleGroup(Chat chat) {
        ZoneId zone = ZoneId.of(chat.getTimezone());
        List<Integer> reminderDays = selectedReminderDays(
                chat.getReminderDaysMask(), chat.getReminderDaysBefore());
        RescheduleSettings settings = new RescheduleSettings(
                zone, chat.isNotificationsEnabled(), chat.getNotificationTime(), reminderDays);
        reschedule(homeworkRepository.findAllGroup(chat), ignored -> settings);
    }

    /**
     * Пересчитывает уже сохранённые напоминания по актуальным настройкам.
     * Нужно после обновления, чтобы старые записи не отправились по прежнему
     * расписанию. Прошедшие и ещё не отправленные напоминания при этом удаляются.
     */
    @Transactional
    public void rescheduleAll() {
        reschedule(homeworkRepository.findAllWithSubjectSpace(), this::settingsFor);
    }

    private RescheduleSettings settingsFor(Homework homework) {
        Subject subject = homework.getSubject();
        if (subject.getUser() != null) {
            User user = subject.getUser();
            return new RescheduleSettings(
                    ZoneId.of(user.getTimezone()), user.isNotificationsEnabled(),
                    user.getNotificationTime(), selectedReminderDays(
                            user.getReminderDaysMask(), user.getReminderDaysBefore()));
        }
        if (subject.getChat() != null) {
            Chat chat = subject.getChat();
            return new RescheduleSettings(
                    ZoneId.of(chat.getTimezone()), chat.isNotificationsEnabled(),
                    chat.getNotificationTime(), selectedReminderDays(
                            chat.getReminderDaysMask(), chat.getReminderDaysBefore()));
        }
        return null;
    }

    /**
     * Загружает уведомления всех заданий одним запросом и сохраняет только отличия
     * желаемого расписания от уже записанного.
     */
    private void reschedule(List<Homework> homeworks, Function<Homework, RescheduleSettings> settingsFor) {
        List<Homework> toSchedule = new ArrayList<>();
        Map<Long, RescheduleSettings> settingsByHomework = new HashMap<>();
        for (Homework homework : homeworks) {
            RescheduleSettings settings = settingsFor.apply(homework);
            if (settings == null) continue;
            if (!settings.notificationsEnabled() || homework.getDueDate() == null
                    || settings.notificationTime() == null) {
                removeUnsent(homework);
                continue;
            }
            toSchedule.add(homework);
            settingsByHomework.put(homework.getId(), settings);
        }
        if (toSchedule.isEmpty()) return;

        List<Long> homeworkIds = new ArrayList<>(toSchedule.size());
        for (Homework homework : toSchedule) {
            homeworkIds.add(homework.getId());
        }
        Map<Long, List<NotificationSnapshot>> snapshotsByHomework = new HashMap<>();
        for (NotificationSnapshot snapshot : notificationRepository.findSnapshotsByHomeworkIds(homeworkIds)) {
            snapshotsByHomework.computeIfAbsent(snapshot.getHomeworkId(), ignored -> new ArrayList<>())
                    .add(snapshot);
        }

        for (Homework homework : toSchedule) {
            RescheduleSettings settings = settingsByHomework.get(homework.getId());
            Map<NotificationKind, Instant> desired = calculateSchedule(
                    homework, settings.zone(), settings.notificationsEnabled(),
                    settings.notificationTime(), settings.reminderDays(), Instant.now());
            applySchedule(homework, desired,
                    snapshotsByHomework.getOrDefault(homework.getId(), List.of()));
        }
    }

    private void applySchedule(Homework homework, Map<NotificationKind, Instant> desired,
                               List<NotificationSnapshot> existing) {
        Map<NotificationKind, NotificationSnapshot> existingByKind =
                new EnumMap<>(NotificationKind.class);
        for (NotificationSnapshot snapshot : existing) {
            existingByKind.put(snapshot.getKind(), snapshot);
        }

        for (Map.Entry<NotificationKind, Instant> entry : desired.entrySet()) {
            NotificationKind kind = entry.getKey();
            Instant scheduledAt = entry.getValue();
            NotificationSnapshot current = existingByKind.remove(kind);
            if (current == null) {
                Notification notification = new Notification();
                notification.setHomework(homework);
                notification.setKind(kind);
                notification.setScheduledAt(scheduledAt);
                notificationRepository.save(notification);
            } else if (current.getSentAt() == null
                    && !scheduledAt.equals(current.getScheduledAt())) {
                // Условие sentAt is null в запросе не даёт затереть claim отправителя.
                notificationRepository.updateScheduledAtIfUnsent(current.getId(), scheduledAt);
            }
        }
        for (NotificationSnapshot stale : existingByKind.values()) {
            if (stale.getSentAt() == null) {
                notificationRepository.deleteUnsentById(stale.getId());
            }
        }
    }

    private record RescheduleSettings(ZoneId zone, boolean notificationsEnabled,
                                      LocalTime notificationTime, List<Integer> reminderDays) { }

    public static int effectiveReminderDaysMask(int configuredMask, int fallbackSingleDay) {
        if (configuredMask >= 0) return configuredMask & ALL_REMINDER_DAYS_MASK;
        int fallback = fallbackSingleDay >= MIN_REMINDER_DAYS_BEFORE
                && fallbackSingleDay <= MAX_REMINDER_DAYS_BEFORE
                ? fallbackSingleDay : DEFAULT_REMINDER_DAYS_BEFORE;
        return 1 << (fallback - 1);
    }

    public static List<Integer> selectedReminderDays(int configuredMask, int fallbackSingleDay) {
        int mask = effectiveReminderDaysMask(configuredMask, fallbackSingleDay);
        List<Integer> days = new ArrayList<>();
        for (int day = MIN_REMINDER_DAYS_BEFORE; day <= MAX_REMINDER_DAYS_BEFORE; day++) {
            if ((mask & (1 << (day - 1))) != 0) days.add(day);
        }
        return List.copyOf(days);
    }

    public static int toggleReminderDay(int configuredMask, int fallbackSingleDay, int day) {
        if (day < MIN_REMINDER_DAYS_BEFORE || day > MAX_REMINDER_DAYS_BEFORE) {
            throw new IllegalArgumentException("Напоминание можно поставить за 1-6 дней до срока");
        }
        return effectiveReminderDaysMask(configuredMask, fallbackSingleDay) ^ (1 << (day - 1));
    }

    public static int allReminderDaysMask() {
        return ALL_REMINDER_DAYS_MASK;
    }

    private static Instant nextMorningAtSeven(Instant now, ZoneId zone) {
        ZonedDateTime current = now.atZone(zone);
        ZonedDateTime morning = current.toLocalDate().atTime(7, 0).atZone(zone);
        if (morning.toInstant().isAfter(now)) return morning.toInstant();
        return current.toLocalDate().plusDays(1).atTime(7, 0).atZone(zone).toInstant();
    }

    @Transactional
    public void removeUnsent(Homework homework) {
        notificationRepository.deleteUnsentByHomework(homework);
    }

    /**
     * Удаляет все уведомления задания (и отправленные, и нет). Используется перед
     * удалением самого задания, чтобы не упереться в внешний ключ notifications.homework_id.
     */
    @Transactional
    public void removeAll(Homework homework) {
        notificationRepository.deleteAllByHomework(homework);
    }

    @Transactional
    public int claim(long notificationId, Instant claimedAt) {
        return notificationRepository.claimForSending(notificationId, claimedAt);
    }

    @Transactional
    public void releaseClaim(long notificationId, Instant claimedAt) {
        notificationRepository.releaseClaim(notificationId, claimedAt);
    }

    @Transactional
    public void deleteNotification(long notificationId) {
        notificationRepository.deleteById(notificationId);
    }
}
