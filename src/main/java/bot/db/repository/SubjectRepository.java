package bot.db.repository;

import bot.db.Chat;
import bot.db.Subject;
import bot.db.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface SubjectRepository extends JpaRepository<Subject, Long> {

    List<Subject> findAllByUserOrderByNameAsc(User user);

    List<Subject> findAllByChatOrderByNameAsc(Chat chat);

    @Query("""
            select s from Subject s
            where s.user = :user and lower(s.name) = lower(:name)
            """)
    Optional<Subject> findPersonalByExactNameIgnoreCase(
            @Param("user") User user, @Param("name") String name);

    @Query("""
            select s from Subject s
            where s.chat = :chat and lower(s.name) = lower(:name)
            """)
    Optional<Subject> findGroupByExactNameIgnoreCase(
            @Param("chat") Chat chat, @Param("name") String name);

    boolean existsByIdAndUser(Long id, User user);

    boolean existsByIdAndChat(Long id, Chat chat);
}
