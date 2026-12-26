package bot.func;

import bot.Domashka.DialogState;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/** Диалог изолирован по паре Telegram chat_id/user_id. */
@Component
public class DialogSessionStore {
    private record Key(Long chatId, Long userId) { }
    public record ActiveDialog(long userId, DialogSession session) { }
    private final ConcurrentMap<Key, DialogSession> sessions = new ConcurrentHashMap<>();

    public DialogSession get(long chatId, long userId) {
        DialogSession session = sessions.computeIfAbsent(new Key(chatId, userId), ignored -> new DialogSession());
        session.touch();
        return session;
    }

    public List<ActiveDialog> findActiveGroup(long chatId) {
        return sessions.entrySet().stream()
                .filter(entry -> entry.getKey().chatId() == chatId
                        && entry.getValue().getState() != DialogState.IDLE)
                .map(entry -> new ActiveDialog(entry.getKey().userId(), entry.getValue()))
                .toList();
    }

    public void clearNavigationMessage(long chatId, Integer messageId) {
        if (messageId == null) return;
        for (var entry : sessions.entrySet()) {
            if (entry.getKey().chatId() == chatId
                    && Objects.equals(entry.getValue().getNavigationMessageId(), messageId)) {
                entry.getValue().setNavigationMessageId(null);
            }
        }
    }

    public void clear(long chatId, long userId) {
        sessions.remove(new Key(chatId, userId));
    }
}
