package bot.func;

import bot.db.Homework;
import bot.db.Notification;
import bot.db.NotificationKind;
import bot.db.Subject;
import bot.db.User;
import bot.db.Chat;
import bot.db.repository.NotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.meta.api.methods.ParseMode;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.generics.TelegramClient;

import java.time.Instant;
import java.time.format.DateTimeFormatter;

/** Отправляет наступившие напоминания и не даёт двум запускам отправить одно и то же. */
@Component
public class NotificationSender {

    private static final Logger log = LoggerFactory.getLogger(NotificationSender.class);
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm");

    private final NotificationRepository notificationRepository;
    private final NotificationService notificationService;
    private final TelegramClient telegramClient;

    public NotificationSender(NotificationRepository notificationRepository,
                              NotificationService notificationService,
                              TelegramClient telegramClient) {
        this.notificationRepository = notificationRepository;
        this.notificationService = notificationService;
        this.telegramClient = telegramClient;
    }

    @Scheduled(initialDelay = 30_000, fixedDelay = 30_000)
    public void sendDueNotifications() {
        for (Notification notification : notificationRepository.findDueToSend(Instant.now())) {
            Instant claimedAt = Instant.now();
            if (notificationService.claim(notification.getId(), claimedAt) == 0) {
                continue;
            }
            try {
                Long chatId = recipientChatId(notification);
                if (chatId == null || !notificationsEnabled(notification)) {
                    notificationService.deleteNotification(notification.getId());
                    continue;
                }
                telegramClient.execute(SendMessage.builder()
                        .chatId(Long.toString(chatId))
                        .text(notificationText(notification))
                        .parseMode(ParseMode.HTML)
                        .build());
            } catch (Exception exception) {
                notificationService.releaseClaim(notification.getId(), claimedAt);
                log.warn("Не удалось отправить уведомление {}", notification.getId(), exception);
            }
        }
    }

    private boolean notificationsEnabled(Notification notification) {
        Subject subject = notification.getHomework().getSubject();
        if (subject.getUser() != null) return subject.getUser().isNotificationsEnabled();
        if (subject.getChat() != null) return subject.getChat().isNotificationsEnabled();
        return false;
    }

    private Long recipientChatId(Notification notification) {
        Subject subject = notification.getHomework().getSubject();
        User user = subject.getUser();
        if (user != null) return user.getTelegramId();
        Chat chat = subject.getChat();
        return chat == null ? null : chat.getTelegramChatId();
    }

    private String notificationText(Notification notification) {
        Homework homework = notification.getHomework();
        String title = notification.getKind() == NotificationKind.DUE_DAY
                ? "⏰ <b>Сегодня срок сдачи</b>"
                : "⏰ <b>Напоминание о домашке</b>";
        String deadline = homework.getDueDate().format(DATE_FORMAT);
        if (homework.getDueTime() != null) {
            deadline += " " + homework.getDueTime().format(TIME_FORMAT);
        }
        return title + "\n\n"
                + "📖 <b>Предмет: " + escapeHtml(homework.getSubject().getName()) + "</b>\n"
                + escapeHtml(homework.getDescription()) + "\n"
                + "<b>Срок:</b> " + deadline;
    }

    private static String escapeHtml(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
