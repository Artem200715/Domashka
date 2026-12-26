package bot.func;

import bot.db.Chat;
import bot.db.Homework;
import bot.db.Notification;
import bot.db.NotificationKind;
import bot.db.Subject;
import bot.db.User;
import bot.db.repository.HomeworkCompletionRepository;
import bot.db.repository.NotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.meta.api.methods.ParseMode;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.generics.TelegramClient;

import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Отправляет наступившие напоминания и не даёт двум запускам отправить одно и то же. */
@Component
public class NotificationSender {

    private static final Logger log = LoggerFactory.getLogger(NotificationSender.class);
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm");

    private final NotificationRepository notificationRepository;
    private final HomeworkCompletionRepository completionRepository;
    private final NotificationService notificationService;
    private final TelegramClient telegramClient;

    public NotificationSender(NotificationRepository notificationRepository,
                              HomeworkCompletionRepository completionRepository,
                              NotificationService notificationService,
                              TelegramClient telegramClient) {
        this.notificationRepository = notificationRepository;
        this.completionRepository = completionRepository;
        this.notificationService = notificationService;
        this.telegramClient = telegramClient;
    }

    @Scheduled(initialDelay = 30_000, fixedDelay = 30_000)
    public void sendDueNotifications() {
        Map<Long, List<Notification>> batches = new LinkedHashMap<>();
        for (Notification notification : notificationRepository.findDueToSend(Instant.now())) {
            Long recipientId = recipientChatId(notification);
            if (recipientId != null) {
                batches.computeIfAbsent(recipientId, ignored -> new ArrayList<>()).add(notification);
            }
        }
        for (Map.Entry<Long, List<Notification>> batch : batches.entrySet()) {
            sendBatch(batch.getKey(), batch.getValue());
        }
    }

    private void sendBatch(long recipientChatId, List<Notification> notifications) {
        Recipient recipient = recipient(notifications.get(0));
        if (recipient == null) return;

        Instant claimedAt = Instant.now();
        List<Notification> active = new ArrayList<>();
        for (Notification notification : notifications) {
            if (notificationService.claim(notification.getId(), claimedAt) == 0) {
                continue;
            }
            if (!notificationsEnabled(notification)) {
                continue;
            }
            if (!recipient.group && completedByRecipient(notification)) {
                continue;
            }
            active.add(notification);
        }
        if (active.isEmpty()) return;

        List<Homework> homeworks = uniqueHomeworks(active);
        Set<Long> expiredIds = new LinkedHashSet<>();
        for (Notification notification : active) {
            if (notification.getKind() == NotificationKind.EXPIRED) {
                expiredIds.add(notification.getHomework().getId());
            }
        }
        try {
            telegramClient.execute(SendMessage.builder()
                    .chatId(Long.toString(recipientChatId))
                    .text(batchText(recipient, homeworks, expiredIds))
                    .parseMode(ParseMode.HTML)
                    .build());
        } catch (Exception exception) {
            for (Notification notification : active) {
                notificationService.releaseClaim(notification.getId(), claimedAt);
            }
            log.warn("Не удалось отправить уведомления получателю {}", recipientChatId, exception);
        }
    }

    private List<Homework> uniqueHomeworks(List<Notification> notifications) {
        Map<Long, Homework> unique = new LinkedHashMap<>();
        for (Notification notification : notifications) {
            Homework homework = notification.getHomework();
            unique.putIfAbsent(homework.getId(), homework);
        }
        List<Homework> result = new ArrayList<>(unique.values());
        result.sort(Comparator.comparing(Homework::getDueDate)
                .thenComparing(Homework::getDueTime, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(homework -> homework.getSubject().getName(), String.CASE_INSENSITIVE_ORDER));
        return result;
    }

    private String batchText(Recipient recipient, List<Homework> homeworks, Set<Long> expiredIds) {
        TreeMap<LocalDate, List<Homework>> byDate = new TreeMap<>();
        for (Homework homework : homeworks) {
            byDate.computeIfAbsent(homework.getDueDate(), ignored -> new ArrayList<>()).add(homework);
        }
        boolean singleDate = byDate.size() == 1;
        int total = homeworks.size();
        StringBuilder text = new StringBuilder();
        if (recipient.group) {
            text.append("📚 <b>Домашка");
            if (singleDate) text.append(" на ").append(byDate.firstKey().format(DATE_FORMAT));
            text.append("</b>");
        } else {
            text.append("⏰ <b>").append(total == 1 ? "Невыполненная домашка" : "Невыполненные домашки");
            if (singleDate) text.append(" на ").append(byDate.firstKey().format(DATE_FORMAT));
            text.append("</b>");
        }

        int number = 1;
        for (Map.Entry<LocalDate, List<Homework>> group : byDate.entrySet()) {
            if (!singleDate) {
                text.append("\n\n").append(heading("📅 " + group.getKey().format(DATE_FORMAT) + ":"));
            }
            Map<String, List<Homework>> bySubject = new LinkedHashMap<>();
            for (Homework homework : group.getValue()) {
                bySubject.computeIfAbsent(homework.getSubject().getName(), ignored -> new ArrayList<>())
                        .add(homework);
            }
            for (Map.Entry<String, List<Homework>> subjectGroup : bySubject.entrySet()) {
                text.append("\n\n").append(heading("📖 Предмет: " + subjectGroup.getKey()));
                for (Homework homework : subjectGroup.getValue()) {
                    boolean expired = expiredIds.contains(homework.getId());
                    if (expired) text.append("\n\n⌛ <b>Срок истёк</b>");
                    text.append(expired ? "\n<b>" : "\n\n<b>").append(number++).append(".</b>\n")
                            .append("<blockquote>").append(escapeHtml(homework.getDescription())).append("</blockquote>")
                            .append("\n").append(deadlineText(homework));
                }
            }
        }
        return text.toString();
    }

    private String deadlineText(Homework homework) {
        String deadline = homework.getDueDate().format(DATE_FORMAT);
        if (homework.getDueTime() != null) {
            deadline += " " + homework.getDueTime().format(TIME_FORMAT);
        }
        return "<b>Срок:</b> " + deadline;
    }

    private boolean completedByRecipient(Notification notification) {
        User user = notification.getHomework().getSubject().getUser();
        return user != null && completionRepository.findByHomeworkAndUser(
                notification.getHomework(), user).isPresent();
    }

    private boolean notificationsEnabled(Notification notification) {
        Subject subject = notification.getHomework().getSubject();
        if (subject.getUser() != null) return subject.getUser().isNotificationsEnabled();
        if (subject.getChat() != null) return subject.getChat().isNotificationsEnabled();
        return false;
    }

    private Long recipientChatId(Notification notification) {
        Recipient recipient = recipient(notification);
        return recipient == null ? null : recipient.chatId;
    }

    private Recipient recipient(Notification notification) {
        Subject subject = notification.getHomework().getSubject();
        User user = subject.getUser();
        if (user != null) return new Recipient(user.getTelegramId(), false, user);
        Chat chat = subject.getChat();
        if (chat != null) return new Recipient(chat.getTelegramChatId(), true, null);
        return null;
    }

    private static String heading(String value) {
        return "<b>" + escapeHtml(value) + "</b>";
    }

    private static String escapeHtml(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private record Recipient(long chatId, boolean group, User user) { }
}
