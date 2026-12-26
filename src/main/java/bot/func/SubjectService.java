package bot.func;

import bot.db.Chat;
import bot.db.Subject;
import bot.db.User;
import bot.db.repository.HomeworkRepository;
import bot.db.repository.SubjectRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class SubjectService {

    private final SubjectRepository subjectRepository;
    private final HomeworkRepository homeworkRepository;

    public SubjectService(SubjectRepository subjectRepository, HomeworkRepository homeworkRepository) {
        this.subjectRepository = subjectRepository;
        this.homeworkRepository = homeworkRepository;
    }

    @Transactional(readOnly = true)
    public List<Subject> getPersonalSubjects(User user) {
        return subjectRepository.findAllByUserOrderByNameAsc(user);
    }

    @Transactional(readOnly = true)
    public List<Subject> getGroupSubjects(Chat chat) {
        return subjectRepository.findAllByChatOrderByNameAsc(chat);
    }

    @Transactional
    public Subject findOrCreatePersonal(User user, String exactName) {
        String name = exactName == null ? null : exactName.strip();
        validateName(name);
        return subjectRepository.findPersonalByExactNameIgnoreCase(user, name)
                .orElseGet(() -> {
                    Subject subject = new Subject();
                    subject.setUser(user);
                    subject.setName(name.toLowerCase(java.util.Locale.ROOT));
                    return subjectRepository.save(subject);
                });
    }

    @Transactional
    public Subject findOrCreateGroup(Chat chat, String exactName) {
        String name = exactName == null ? null : exactName.strip();
        validateName(name);
        return subjectRepository.findGroupByExactNameIgnoreCase(chat, name)
                .orElseGet(() -> {
                    Subject subject = new Subject();
                    subject.setChat(chat);
                    subject.setName(name.toLowerCase(java.util.Locale.ROOT));
                    return subjectRepository.save(subject);
                });
    }

    @Transactional(readOnly = true)
    public boolean personalSubjectExists(User user, String exactName) {
        String name = exactName == null ? null : exactName.strip();
        validateName(name);
        return subjectRepository.findPersonalByExactNameIgnoreCase(user, name).isPresent();
    }

    @Transactional(readOnly = true)
    public boolean groupSubjectExists(Chat chat, String exactName) {
        String name = exactName == null ? null : exactName.strip();
        validateName(name);
        return subjectRepository.findGroupByExactNameIgnoreCase(chat, name).isPresent();
    }

    @Transactional
    public void rename(Subject subject, String newName) {
        validateName(newName);
        subject.setName(newName);
        subjectRepository.save(subject);
    }

    @Transactional
    public void deleteIfEmpty(Subject subject) {
        if (homeworkRepository.existsBySubject(subject)) {
            throw new IllegalStateException("Нельзя удалить предмет, пока в нём есть задания");
        }
        subjectRepository.delete(subject);
    }

    private static void validateName(String name) {
        if (name == null || name.isEmpty()) {
            throw new IllegalArgumentException("Название предмета не может быть пустым");
        }
        if (name.length() > 100) {
            throw new IllegalArgumentException("Название предмета не должно превышать 100 символов");
        }
    }
}
