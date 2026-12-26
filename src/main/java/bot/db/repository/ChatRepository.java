package bot.db.repository;

import bot.db.Chat;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ChatRepository extends JpaRepository<Chat, Long> {
    Optional<Chat> findByTelegramChatId(Long telegramChatId);
}
