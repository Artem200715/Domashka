package bot.func;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Переносит старые расписания напоминаний на настройки пространства после запуска. */
@Component
public class NotificationBootstrap {

    private static final Logger log = LoggerFactory.getLogger(NotificationBootstrap.class);

    private final NotificationService notificationService;

    public NotificationBootstrap(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void rescheduleStoredNotifications() {
        try {
            notificationService.rescheduleAll();
        } catch (Exception exception) {
            log.warn("Не удалось пересчитать сохранённые уведомления при запуске", exception);
        }
    }
}
