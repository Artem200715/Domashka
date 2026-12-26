package bot.func;

import bot.db.Chat;
import bot.db.Homework;
import bot.db.Notification;
import bot.db.NotificationKind;
import bot.db.Subject;
import bot.db.User;
import bot.db.repository.HomeworkRepository;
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
import java.util.List;
import java.util.Map;

@Service
public class NotificationService {

    public static final LocalTime DEFAULT_NOTIFICATION_TIME = LocalTime.of(16, 0);
    public static final int DEFAULT_REMINDER_DAYS_BEFORE = 1;
    public static final int MIN_REMINDER_DAYS_BEFORE = 1;
    public static final int MAX_REMINDER_DAYS_BEFORE = 6;
    public static final int UNSET_REMINDER_DAYS_MASK = -1;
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
        if (!notificationsEnabled || homework.getDueDate() == null || notificationTime == null) {
            removeUnsent(homework);
            return;
        }

        LocalDate dueDate = homework.getDueDate();
        LocalTime dueTime = homework.getDueTime();
        Instant now = Instant.now();
        Map<NotificationKind, Instant> schedules = new EnumMap<>(NotificationKind.class);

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

        for (NotificationKind kind : NotificationKind.values()) {
            Instant scheduledAt = schedules.get(kind);
            var existing = notificationRepository.findByHomeworkAndKind(homework, kind);
            if (existing.isPresent() && existing.get().getSentAt() != null) {
                // Уже отправленное напоминание не повторяем.
                continue;
            }
            if (scheduledAt == null) {
                existing.ifPresent(notificationRepository::delete);
                continue;
            }

            Notification notification = existing.orElseGet(Notification::new);
            notification.setHomework(homework);
            notification.setKind(kind);
            notification.setScheduledAt(scheduledAt);
            notificationRepository.save(notification);
        }
    }

    @Transactional
    public void reschedulePersonal(User user) {
        ZoneId zone = ZoneId.of(user.getTimezone());
        List<Integer> reminderDays = selectedReminderDays(
                user.getReminderDaysMask(), user.getReminderDaysBefore());
        for (Homework homework : homeworkRepository.findAllPersonal(user)) {
            recalculate(homework, zone, user.isNotificationsEnabled(),
                    user.getNotificationTime(), reminderDays);
        }
    }

    @Transactional
    public void rescheduleGroup(Chat chat) {
        ZoneId zone = ZoneId.of(chat.getTimezone());
        List<Integer> reminderDays = selectedReminderDays(
                chat.getReminderDaysMask(), chat.getReminderDaysBefore());
        for (Homework homework : homeworkRepository.findAllGroup(chat)) {
            recalculate(homework, zone, chat.isNotificationsEnabled(),
                    chat.getNotificationTime(), reminderDays);
        }
    }

    /**
     * Пересчитывает уже сохранённые напоминания по актуальным настройкам.
     * Нужно после обновления, чтобы старые записи не отправились по прежнему
     * расписанию. Прошедшие и ещё не отправленные напоминания при этом удаляются.
     */
    @Transactional
    public void rescheduleAll() {
        for (Homework homework : homeworkRepository.findAllWithSubjectSpace()) {
            Subject subject = homework.getSubject();
            if (subject.getUser() != null) {
                User user = subject.getUser();
                List<Integer> reminderDays = selectedReminderDays(
                        user.getReminderDaysMask(), user.getReminderDaysBefore());
                recalculate(homework, ZoneId.of(user.getTimezone()), user.isNotificationsEnabled(),
                        user.getNotificationTime(), reminderDays);
            } else if (subject.getChat() != null) {
                Chat chat = subject.getChat();
                List<Integer> reminderDays = selectedReminderDays(
                        chat.getReminderDaysMask(), chat.getReminderDaysBefore());
                recalculate(homework, ZoneId.of(chat.getTimezone()), chat.isNotificationsEnabled(),
                        chat.getNotificationTime(), reminderDays);
            }
        }
    }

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
