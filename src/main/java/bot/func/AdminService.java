package bot.func;

import bot.db.Chat;
import bot.db.User;
import bot.db.repository.ChatRepository;
import bot.db.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Операции админ-панели: рассылка и управление уведомлениями всех пространств. */
@Service
public class AdminService {

    private final UserRepository userRepository;
    private final ChatRepository chatRepository;
    private final NotificationService notificationService;

    public AdminService(UserRepository userRepository, ChatRepository chatRepository,
                        NotificationService notificationService) {
        this.userRepository = userRepository;
        this.chatRepository = chatRepository;
        this.notificationService = notificationService;
    }

    @Transactional(readOnly = true)
    public List<User> allUsers() {
        return userRepository.findAll();
    }

    @Transactional(readOnly = true)
    public List<Chat> allChats() {
        return chatRepository.findAll();
    }

    @Transactional(readOnly = true)
    public List<Long> allRecipientChatIds() {
        Set<Long> ids = new LinkedHashSet<>();
        for (User user : userRepository.findAll()) ids.add(user.getTelegramId());
        for (Chat chat : chatRepository.findAll()) ids.add(chat.getTelegramChatId());
        return new ArrayList<>(ids);
    }

    @Transactional(readOnly = true)
    public boolean areNotificationsMutedByAdmin() {
        for (User user : userRepository.findAll()) {
            if (user.getNotificationsEnabledBeforeAdminMute() != null) return true;
        }
        for (Chat chat : chatRepository.findAll()) {
            if (chat.getNotificationsEnabledBeforeAdminMute() != null) return true;
        }
        return false;
    }

    @Transactional
    public void muteNotificationsForEveryone(long excludedTelegramId) {
        for (User user : userRepository.findAll()) {
            if (Long.valueOf(excludedTelegramId).equals(user.getTelegramId())) continue;
            if (user.getNotificationsEnabledBeforeAdminMute() != null) continue;
            user.setNotificationsEnabledBeforeAdminMute(user.isNotificationsEnabled());
            user.setNotificationsEnabled(false);
            notificationService.reschedulePersonal(user);
        }
        for (Chat chat : chatRepository.findAll()) {
            if (chat.getNotificationsEnabledBeforeAdminMute() != null) continue;
            chat.setNotificationsEnabledBeforeAdminMute(chat.isNotificationsEnabled());
            chat.setNotificationsEnabled(false);
            notificationService.rescheduleGroup(chat);
        }
    }

    @Transactional
    public void unmuteNotificationsForEveryone() {
        for (User user : userRepository.findAll()) {
            Boolean previous = user.getNotificationsEnabledBeforeAdminMute();
            if (previous == null) continue;
            user.setNotificationsEnabled(previous);
            user.setNotificationsEnabledBeforeAdminMute(null);
            notificationService.reschedulePersonal(user);
        }
        for (Chat chat : chatRepository.findAll()) {
            Boolean previous = chat.getNotificationsEnabledBeforeAdminMute();
            if (previous == null) continue;
            chat.setNotificationsEnabled(previous);
            chat.setNotificationsEnabledBeforeAdminMute(null);
            notificationService.rescheduleGroup(chat);
        }
    }
}
