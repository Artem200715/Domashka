package bot.func;

import bot.db.Homework;
import bot.db.repository.HomeworkRepository;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/** Раз в сутки удаляет домашние задания, добавленные больше полугода назад. */
@Component
public class HomeworkCleanup {

    private static final int RETENTION_DAYS = 180;

    private final HomeworkRepository homeworkRepository;
    private final HomeworkService homeworkService;

    public HomeworkCleanup(HomeworkRepository homeworkRepository, HomeworkService homeworkService) {
        this.homeworkRepository = homeworkRepository;
        this.homeworkService = homeworkService;
    }

    @Scheduled(cron = "0 0 3 * * *")
    public void deleteExpired() {
        Instant cutoff = Instant.now().minus(RETENTION_DAYS, ChronoUnit.DAYS);
        for (Homework homework : homeworkRepository.findAllByCreatedAtBefore(cutoff)) {
            homeworkService.delete(homework);
        }
    }
}
