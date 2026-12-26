package bot.func;

import bot.db.Chat;
import bot.db.User;
import bot.db.repository.ChatRepository;
import bot.db.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SpaceService {

    private static final String DEFAULT_TIMEZONE = "Europe/Moscow";

    private final UserRepository userRepository;
    private final ChatRepository chatRepository;

    public SpaceService(UserRepository userRepository, ChatRepository chatRepository) {
        this.userRepository = userRepository;
        this.chatRepository = chatRepository;
    }

    @Transactional
    public User getOrCreateUser(long telegramUserId, String username) {
        return userRepository.findByTelegramId(telegramUserId).map(user -> {
            user.setUsername(username);
            return user;
        }).orElseGet(() -> {
            User user = new User();
            user.setTelegramId(telegramUserId);
            user.setUsername(username);
            user.setTimezone(DEFAULT_TIMEZONE);
            return userRepository.save(user);
        });
    }

    @Transactional
    public Chat getOrCreateChat(long telegramChatId, String title) {
        return chatRepository.findByTelegramChatId(telegramChatId).map(chat -> {
            chat.setTitle(title);
            return chat;
        }).orElseGet(() -> {
            Chat chat = new Chat();
            chat.setTelegramChatId(telegramChatId);
            chat.setTitle(title);
            chat.setTimezone(DEFAULT_TIMEZONE);
            return chatRepository.save(chat);
        });
    }

    @Transactional(readOnly = true)
    public User getUser(long telegramUserId) {
        return userRepository.findByTelegramId(telegramUserId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не зарегистрирован"));
    }

    @Transactional(readOnly = true)
    public Chat getChat(long telegramChatId) {
        return chatRepository.findByTelegramChatId(telegramChatId)
                .orElseThrow(() -> new IllegalArgumentException("Группа ещё не зарегистрирована"));
    }

    @Transactional
    public User saveUser(User user) {
        return userRepository.save(user);
    }

    @Transactional
    public Chat saveChat(Chat chat) {
        return chatRepository.save(chat);
    }
}
