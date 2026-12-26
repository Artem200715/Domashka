package bot.func;

import bot.db.Chat;
import bot.db.Subscription;
import bot.db.SubscriptionStatus;
import bot.db.User;
import bot.db.repository.SubscriptionRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * Основа подписок. Пока не подключена к экранам и не ограничивает доступ:
 * включение проверки задаётся свойством bot.subscriptions.enforcement-enabled.
 */
@Service
public class SubscriptionService {

    private final SubscriptionRepository subscriptionRepository;
    private final boolean enforcementEnabled;

    public SubscriptionService(SubscriptionRepository subscriptionRepository,
                               @Value("${bot.subscriptions.enforcement-enabled:false}") boolean enforcementEnabled) {
        this.subscriptionRepository = subscriptionRepository;
        this.enforcementEnabled = enforcementEnabled;
    }

    /** Личная подписка: владелец и плательщик - один и тот же пользователь. */
    @Transactional
    public Subscription activatePersonal(User user, Instant expiresAt) {
        if (user == null) throw new IllegalArgumentException("Пользователь обязателен");
        validateExpiry(expiresAt);
        Subscription subscription = subscriptionRepository
                .findFirstByPayerAndChatIsNullOrderByExpiresAtDesc(user)
                .orElseGet(Subscription::new);
        subscription.setPayer(user);
        subscription.setChat(null);
        subscription.setStatus(SubscriptionStatus.ACTIVE);
        subscription.setExpiresAt(expiresAt);
        return subscriptionRepository.save(subscription);
    }

    /**
     * Подписка группы. Плательщик - администратор группы, который её оформил.
     * Перед вызовом бот должен проверить его актуальные права администратора
     * через Telegram: сама база статус администратора знать не может.
     */
    @Transactional
    public Subscription activateGroup(Chat chat, User adminPayer, Instant expiresAt) {
        if (chat == null) throw new IllegalArgumentException("Группа обязательна");
        if (adminPayer == null) throw new IllegalArgumentException("Плательщик обязателен");
        validateExpiry(expiresAt);
        Subscription subscription = subscriptionRepository.findFirstByChatOrderByExpiresAtDesc(chat)
                .orElseGet(Subscription::new);
        subscription.setChat(chat);
        subscription.setPayer(adminPayer);
        subscription.setStatus(SubscriptionStatus.ACTIVE);
        subscription.setExpiresAt(expiresAt);
        return subscriptionRepository.save(subscription);
    }

    @Transactional(readOnly = true)
    public boolean hasActivePersonal(User user) {
        return subscriptionRepository.countActivePersonal(
                user, SubscriptionStatus.ACTIVE, Instant.now()) > 0;
    }

    @Transactional(readOnly = true)
    public boolean hasActiveGroup(Chat chat) {
        return subscriptionRepository.countActiveGroup(
                chat, SubscriptionStatus.ACTIVE, Instant.now()) > 0;
    }

    /**
     * Единая точка проверки доступа в будущем. Пока флаг выключен, всегда true.
     */
    @Transactional(readOnly = true)
    public boolean hasAccess(User user, Chat chat) {
        if (!enforcementEnabled) return true;
        return chat == null ? hasActivePersonal(user) : hasActiveGroup(chat);
    }

    private static void validateExpiry(Instant expiresAt) {
        if (expiresAt == null) throw new IllegalArgumentException("Срок подписки обязателен");
        if (!expiresAt.isAfter(Instant.now())) {
            throw new IllegalArgumentException("Срок подписки должен быть в будущем");
        }
    }
}
