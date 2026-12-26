package bot.db.repository;

import bot.db.Chat;
import bot.db.Subscription;
import bot.db.SubscriptionStatus;
import bot.db.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface SubscriptionRepository extends JpaRepository<Subscription, Long> {

    Optional<Subscription> findFirstByPayerAndChatIsNullOrderByExpiresAtDesc(User payer);

    Optional<Subscription> findFirstByChatOrderByExpiresAtDesc(Chat chat);

    List<Subscription> findAllByPayerOrderByExpiresAtDesc(User payer);

    List<Subscription> findAllByChatOrderByExpiresAtDesc(Chat chat);

    @Query("""
            select count(s) from Subscription s
            where s.payer = :payer and s.chat is null
              and s.status = :status and s.expiresAt > :now
            """)
    long countActivePersonal(@Param("payer") User payer,
                             @Param("status") SubscriptionStatus status,
                             @Param("now") Instant now);

    @Query("""
            select count(s) from Subscription s
            where s.chat = :chat
              and s.status = :status and s.expiresAt > :now
            """)
    long countActiveGroup(@Param("chat") Chat chat,
                          @Param("status") SubscriptionStatus status,
                          @Param("now") Instant now);
}
