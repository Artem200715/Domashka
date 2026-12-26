package bot.db.repository;

import bot.db.Homework;
import bot.db.Subject;
import bot.db.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface HomeworkRepository extends JpaRepository<Homework, Long> {

    @Query("""
            select h from Homework h
            join fetch h.subject s
            join fetch h.creator
            where s = :subject
            order by h.dueDate asc, h.dueTime asc, h.createdAt asc
            """)
    List<Homework> findAllBySubjectOrderByDueDateAscDueTimeAscCreatedAtAsc(@Param("subject") Subject subject);

    @Query("""
            select h from Homework h
            join fetch h.subject s
            left join fetch s.user
            left join fetch s.chat
            join fetch h.creator
            where h.id = :id
            """)
    Optional<Homework> findWithSpaceAndCreatorById(@Param("id") Long id);

    boolean existsBySubject(Subject subject);

    List<Homework> findAllByCreatedAtBefore(Instant cutoff);

    @Query("""
            select h from Homework h
            join fetch h.subject s
            left join fetch s.user
            left join fetch s.chat
            """)
    List<Homework> findAllWithSubjectSpace();

    Optional<Homework> findByIdAndCreator(Long id, User creator);

    @Query("""
            select h from Homework h
            join fetch h.subject s
            join fetch h.creator
            where s.user = :user
            order by h.dueDate asc, s.name asc, h.dueTime asc, h.createdAt asc
            """)
    List<Homework> findAllPersonal(@Param("user") User user);

    @Query("""
            select h from Homework h
            join fetch h.subject s
            join fetch h.creator
            where s.chat = :chat
            order by h.dueDate asc, s.name asc, h.dueTime asc, h.createdAt asc
            """)
    List<Homework> findAllGroup(@Param("chat") bot.db.Chat chat);

    @Query("""
            select h from Homework h
            join fetch h.subject s
            join fetch h.creator
            where s.user = :user and h.dueDate = :date
            order by s.name asc, h.dueTime asc, h.createdAt asc
            """)
    List<Homework> findPersonalByDate(
            @Param("user") User user, @Param("date") LocalDate date);

    @Query("""
            select h from Homework h
            join fetch h.subject s
            join fetch h.creator
            where s.chat = :chat and h.dueDate = :date
            order by s.name asc, h.dueTime asc, h.createdAt asc
            """)
    List<Homework> findGroupByDate(
            @Param("chat") bot.db.Chat chat, @Param("date") LocalDate date);

    @Query("""
            select h from Homework h
            join fetch h.subject s
            join fetch h.creator
            where s.user = :user
              and (h.dueDate is null or h.dueDate <= :throughDate)
            order by h.dueDate asc, s.name asc, h.dueTime asc, h.createdAt asc
            """)
    List<Homework> findPersonalAllDueThrough(
            @Param("user") User user, @Param("throughDate") LocalDate throughDate);

    @Query("""
            select h from Homework h
            join fetch h.subject s
            join fetch h.creator
            where s.chat = :chat
              and (h.dueDate is null or h.dueDate <= :throughDate)
            order by h.dueDate asc, s.name asc, h.dueTime asc, h.createdAt asc
            """)
    List<Homework> findGroupAllDueThrough(
            @Param("chat") bot.db.Chat chat, @Param("throughDate") LocalDate throughDate);
}
