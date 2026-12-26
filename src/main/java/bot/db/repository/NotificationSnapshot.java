package bot.db.repository;

import bot.db.NotificationKind;

import java.time.Instant;

/** Состояние сохранённого напоминания, нужное для пересчёта расписания. */
public class NotificationSnapshot {

    private final Long id;
    private final Long homeworkId;
    private final NotificationKind kind;
    private final Instant scheduledAt;
    private final Instant sentAt;

    public NotificationSnapshot(Long id, Long homeworkId, NotificationKind kind,
                                Instant scheduledAt, Instant sentAt) {
        this.id = id;
        this.homeworkId = homeworkId;
        this.kind = kind;
        this.scheduledAt = scheduledAt;
        this.sentAt = sentAt;
    }

    public Long getId() {
        return id;
    }

    public Long getHomeworkId() {
        return homeworkId;
    }

    public NotificationKind getKind() {
        return kind;
    }

    public Instant getScheduledAt() {
        return scheduledAt;
    }

    public Instant getSentAt() {
        return sentAt;
    }
}
