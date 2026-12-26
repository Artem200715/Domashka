package bot.db.repository;

import bot.db.Chat;
import bot.db.Homework;
import bot.db.HomeworkCompletion;
import bot.db.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface HomeworkCompletionRepository extends JpaRepository<HomeworkCompletion, Long> {
    Optional<HomeworkCompletion> findByHomeworkAndUser(Homework homework, User user);
    List<HomeworkCompletion> findAllByHomeworkIn(Collection<Homework> homeworks);
    long countByHomework(Homework homework);
    void deleteAllByHomework(Homework homework);

    @Query("""
            select c from HomeworkCompletion c
            join fetch c.homework h
            join fetch h.subject s
            where c.user = :user and s.user = :user
            order by s.name asc, c.completedAt asc, h.id asc
            """)
    List<HomeworkCompletion> findPersonalCompleted(@Param("user") User user);

    @Query("""
            select c from HomeworkCompletion c
            join fetch c.homework h
            join fetch h.subject s
            where c.user = :user and s.chat = :chat
            order by s.name asc, c.completedAt asc, h.id asc
            """)
    List<HomeworkCompletion> findGroupCompleted(@Param("user") User user, @Param("chat") Chat chat);
}
