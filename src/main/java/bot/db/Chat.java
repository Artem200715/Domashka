package bot.db;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.time.LocalTime;

@Entity(name = "Chat")
@Table(name = "chats")
public class Chat {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id_c", nullable = false, updatable = false)
    private Long id;

    @Column(name = "telegram_chat_id", nullable = false, unique = true)
    private Long telegramChatId;

    @Column(name = "title", length = 255)
    private String title;

    @Column(name = "timezone", nullable = false, length = 64)
    private String timezone = "Europe/Moscow";

    @Column(name = "notifications_enabled", nullable = false)
    private boolean notificationsEnabled = true;

    @Column(name = "notifications_enabled_before_admin_mute")
    private Boolean notificationsEnabledBeforeAdminMute;

    @Column(name = "notification_time", nullable = false, columnDefinition = "time default '16:00:00'")
    private LocalTime notificationTime = LocalTime.of(16, 0);

    @Column(name = "reminder_days_before", nullable = false, columnDefinition = "integer default 1")
    private int reminderDaysBefore = 1;

    @Column(name = "reminder_days_mask", nullable = false, columnDefinition = "integer default -1")
    private int reminderDaysMask = -1;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public Chat() {
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getTelegramChatId() {
        return telegramChatId;
    }

    public void setTelegramChatId(Long telegramChatId) {
        this.telegramChatId = telegramChatId;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getTimezone() {
        return timezone;
    }

    public void setTimezone(String timezone) {
        this.timezone = timezone;
    }

    public boolean isNotificationsEnabled() {
        return notificationsEnabled;
    }

    public void setNotificationsEnabled(boolean notificationsEnabled) {
        this.notificationsEnabled = notificationsEnabled;
    }

    public Boolean getNotificationsEnabledBeforeAdminMute() {
        return notificationsEnabledBeforeAdminMute;
    }

    public void setNotificationsEnabledBeforeAdminMute(Boolean notificationsEnabledBeforeAdminMute) {
        this.notificationsEnabledBeforeAdminMute = notificationsEnabledBeforeAdminMute;
    }

    public LocalTime getNotificationTime() {
        return notificationTime;
    }

    public void setNotificationTime(LocalTime notificationTime) {
        this.notificationTime = notificationTime;
    }

    public int getReminderDaysBefore() {
        return reminderDaysBefore;
    }

    public void setReminderDaysBefore(int reminderDaysBefore) {
        this.reminderDaysBefore = reminderDaysBefore;
    }

    public int getReminderDaysMask() {
        return reminderDaysMask;
    }

    public void setReminderDaysMask(int reminderDaysMask) {
        this.reminderDaysMask = reminderDaysMask;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
