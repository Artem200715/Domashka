package bot.func;

import bot.db.Homework;
import bot.db.HomeworkCompletion;
import bot.db.Subject;
import bot.db.User;
import bot.db.repository.HomeworkCompletionRepository;
import bot.db.repository.HomeworkRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

@Service
public class HomeworkService {

    private final HomeworkRepository homeworkRepository;
    private final HomeworkCompletionRepository completionRepository;
    private final NotificationService notificationService;

    public HomeworkService(HomeworkRepository homeworkRepository,
                           HomeworkCompletionRepository completionRepository,
                           NotificationService notificationService) {
        this.homeworkRepository = homeworkRepository;
        this.completionRepository = completionRepository;
        this.notificationService = notificationService;
    }

    @Transactional
    public Homework create(Subject subject, User creator, String description,
                           LocalDate dueDate, LocalTime dueTime, java.time.ZoneId zone,
                           boolean notificationsEnabled, LocalTime notificationTime,
                           List<Integer> reminderDays) {
        validateDescription(description);
        if (hasDuplicate(subject, description, dueDate, dueTime)) {
            throw new IllegalArgumentException("Такая домашка уже есть.");
        }
        Homework homework = new Homework();
        homework.setSubject(subject);
        homework.setCreator(creator);
        homework.setDescription(description);
        homework.setDueDate(dueDate);
        homework.setDueTime(dueTime);
        Homework saved = homeworkRepository.save(homework);
        notificationService.recalculate(saved, zone, notificationsEnabled,
                notificationTime, reminderDays);
        return saved;
    }

    private boolean hasDuplicate(Subject subject, String description, LocalDate dueDate, LocalTime dueTime) {
        String normalizedDescription = normalizeDescription(description);
        return homeworkRepository.findAllBySubjectOrderByDueDateAscDueTimeAscCreatedAtAsc(subject).stream()
                .anyMatch(existing -> normalizeDescription(existing.getDescription()).equals(normalizedDescription)
                        && Objects.equals(existing.getDueDate(), dueDate)
                        && Objects.equals(existing.getDueTime(), dueTime));
    }

    private static String normalizeDescription(String description) {
        if (description == null) return "";
        return description.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    @Transactional
    public void delete(Homework homework) {
        notificationService.removeAll(homework);
        completionRepository.deleteAllByHomework(homework);
        homeworkRepository.delete(homework);
    }

    @Transactional
    public boolean toggleDone(Homework homework, User user) {
        Optional<HomeworkCompletion> existing =
                completionRepository.findByHomeworkAndUser(homework, user);
        if (existing.isPresent()) {
            completionRepository.delete(existing.get());
            return false;
        }
        HomeworkCompletion completion = new HomeworkCompletion();
        completion.setHomework(homework);
        completion.setUser(user);
        completion.setCompletedAt(Instant.now());
        completionRepository.save(completion);
        return true;
    }

    /** Отмечает задание выполненным. Повторный вызов ничего не меняет. */
    @Transactional
    public void markDone(Homework homework, User user) {
        Optional<HomeworkCompletion> existing =
                completionRepository.findByHomeworkAndUser(homework, user);
        if (existing.isPresent()) return;
        HomeworkCompletion completion = new HomeworkCompletion();
        completion.setHomework(homework);
        completion.setUser(user);
        completion.setCompletedAt(Instant.now());
        completionRepository.save(completion);
    }

    @Transactional(readOnly = true)
    public List<Homework> findAllBySubject(Subject subject) {
        return homeworkRepository.findAllBySubjectOrderByDueDateAscDueTimeAscCreatedAtAsc(subject);
    }

    @Transactional(readOnly = true)
    public List<Homework> personalAll(User user) {
        return homeworkRepository.findAllPersonal(user);
    }

    @Transactional(readOnly = true)
    public List<Homework> groupAll(bot.db.Chat chat) {
        return homeworkRepository.findAllGroup(chat);
    }

    @Transactional(readOnly = true)
    public List<Homework> personalByDate(User user, LocalDate date) {
        return homeworkRepository.findPersonalByDate(user, date);
    }

    @Transactional(readOnly = true)
    public List<Homework> groupByDate(bot.db.Chat chat, LocalDate date) {
        return homeworkRepository.findGroupByDate(chat, date);
    }

    @Transactional(readOnly = true)
    public List<Homework> personalAll(User user, LocalDate throughDate) {
        return homeworkRepository.findPersonalAllDueThrough(user, throughDate);
    }

    @Transactional(readOnly = true)
    public List<Homework> groupAll(bot.db.Chat chat, LocalDate throughDate) {
        return homeworkRepository.findGroupAllDueThrough(chat, throughDate);
    }

    @Transactional(readOnly = true)
    public boolean isDone(Homework homework, User user) {
        return completionRepository.findByHomeworkAndUser(homework, user).isPresent();
    }

    @Transactional(readOnly = true)
    public long completionCount(Homework homework) {
        return completionRepository.countByHomework(homework);
    }

    @Transactional(readOnly = true)
    public List<HomeworkCompletion> personalCompleted(User user) {
        return completionRepository.findPersonalCompleted(user);
    }

    @Transactional(readOnly = true)
    public List<HomeworkCompletion> groupCompleted(bot.db.Chat chat, User user) {
        return completionRepository.findGroupCompleted(user, chat);
    }

    @Transactional(readOnly = true)
    public Optional<Homework> findById(long id) {
        return homeworkRepository.findWithSpaceAndCreatorById(id);
    }

    private static void validateDescription(String description) {
        if (description == null || description.isBlank()) {
            throw new IllegalArgumentException("Описание задания не может быть пустым");
        }
    }
}
