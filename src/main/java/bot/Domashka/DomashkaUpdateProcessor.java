package bot.Domashka;

import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.generics.TelegramClient;

@Component
public class DomashkaUpdateProcessor {

    private final TelegramClient telegramClient;

    public DomashkaUpdateProcessor(TelegramClient telegramClient) {
        this.telegramClient = telegramClient;
    }

    /**
     * Точка входа для входящих обновлений Telegram.
     * Пока это пустая заготовка: бизнес-логика (/add, /dom, кнопки и т.д.) появится позже.
     */
    @Async
    public void process(Update update) {
        // TODO: обработка команд, сообщений и callback-кнопок.
    }
}
