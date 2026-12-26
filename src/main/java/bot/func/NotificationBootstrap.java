package bot.func;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Переносит старые расписания напоминаний на настройки пространства после запуска. */
@Component
public class NotificationBootstrap {

    private static final Logger log = LoggerFactory.getLogger(NotificationBootstrap.class);

    private final NotificationService notificationService;
    private final JdbcTemplate jdbcTemplate;

    public NotificationBootstrap(NotificationService notificationService, JdbcTemplate jdbcTemplate) {
        this.notificationService = notificationService;
        this.jdbcTemplate = jdbcTemplate;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void rescheduleStoredNotifications() {
        try {
            jdbcTemplate.execute("alter table notifications modify column kind varchar(16) not null");
            notificationService.rescheduleAll();
        } catch (Exception exception) {
            log.warn("Не удалось пересчитать сохранённые уведомления при запуске", exception);
        }
    }
}
