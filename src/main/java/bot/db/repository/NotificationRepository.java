package bot.db.repository;

import bot.db.Homework;
import bot.db.Notification;
import bot.db.NotificationKind;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    Optional<Notification> findByHomeworkAndKind(Homework homework, NotificationKind kind);

    List<Notification> findAllByHomework(Homework homework);

    @Query("""
            select new bot.db.repository.NotificationSnapshot(
                n.id, h.id, n.kind, n.scheduledAt, n.sentAt)
            from Notification n
            join n.homework h
            where h.id in :homeworkIds
            """)
    List<NotificationSnapshot> findSnapshotsByHomeworkIds(
            @Param("homeworkIds") Collection<Long> homeworkIds);

    @Modifying
    @Query("""
            update Notification n
            set n.scheduledAt = :scheduledAt
            where n.id = :id and n.sentAt is null
            """)
    int updateScheduledAtIfUnsent(@Param("id") Long id,
                                  @Param("scheduledAt") Instant scheduledAt);

    @Modifying
    @Query("""
            delete from Notification n
            where n.id = :id and n.sentAt is null
            """)
    int deleteUnsentById(@Param("id") Long id);

    @Modifying
    @Query("""
            delete from Notification n
            where n.homework = :homework and n.sentAt is null
            """)
    int deleteUnsentByHomework(@Param("homework") Homework homework);

    @Modifying
    @Query("""
            delete from Notification n
            where n.homework = :homework
            """)
    int deleteAllByHomework(@Param("homework") Homework homework);

    @Modifying
    @Query("""
            delete from Notification n
            where n.sentAt is null
            """)
    int deleteAllUnsent();

    @Query("""
            select n from Notification n
            join fetch n.homework h
            join fetch h.subject s
            left join fetch s.user
            left join fetch s.chat
            where n.sentAt is null and n.scheduledAt <= :now
            order by n.scheduledAt asc
            """)
    List<Notification> findDueToSend(@Param("now") Instant now);

    @Modifying
    @Query("""
            update Notification n
            set n.sentAt = :claimedAt
            where n.id = :id and n.sentAt is null
            """)
    int claimForSending(@Param("id") Long id, @Param("claimedAt") Instant claimedAt);

    @Modifying
    @Query("""
            update Notification n
            set n.sentAt = null
            where n.id = :id and n.sentAt = :claimedAt
            """)
    int releaseClaim(@Param("id") Long id, @Param("claimedAt") Instant claimedAt);
}
