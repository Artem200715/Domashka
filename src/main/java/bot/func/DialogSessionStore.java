package bot.func;

import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/** Диалог изолирован по паре Telegram chat_id/user_id. */
@Component
public class DialogSessionStore {
    private record Key(Long chatId, Long userId) { }
    private final ConcurrentMap<Key, DialogSession> sessions = new ConcurrentHashMap<>();

    public DialogSession get(long chatId, long userId) {
        return sessions.computeIfAbsent(new Key(chatId, userId), ignored -> new DialogSession());
    }

    public void clear(long chatId, long userId) {
        sessions.remove(new Key(chatId, userId));
    }
}
