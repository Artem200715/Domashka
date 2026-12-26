package bot.Domashka;

import java.util.Locale;
import java.util.Optional;

/**
 * Команды бота с их описанием для справки и меню.
 */
public enum BotCommand {
    START("/start", "Регистрация и запуск бота"),
    RESTART("/restart", "Сбросить диалог и начать заново"),
    HELP("/help", "Справка"),
    MENU("/menu", "Главное меню"),
    ADD("/add", "Добавление задания"),
    TODAY("/today", "Задания на сегодня"),
    TOMORROW("/tomorrow", "Задания на завтра"),
    WEEK("/week", "Задания на ближайшие 7 дней"),
    DOM("/dom", "Все задания пространства"),
    SUBJECTS("/subjects", "Список предметов"),
    SETTINGS("/settings", "Настройки");

    private final String command;
    private final String description;

    BotCommand(String command, String description) {
        this.command = command;
        this.description = description;
    }

    public String getCommand() {
        return command;
    }

    public String getDescription() {
        return description;
    }

    /**
     * Распознаёт команду в начале текста.
     *
     * <p>Принимает команду без аргументов, с адресатом {@code @BotName} и с аргументами
     * после пробела. Регистр не важен, аргументы не разбираются. Пустой текст,
     * обычный текст и неизвестные команды дают {@link Optional#empty()}.</p>
     *
     * @param text входящий текст сообщения
     * @return распознанная команда или пустой optional
     */
    public static Optional<BotCommand> from(String text) {
        if (text == null) {
            return Optional.empty();
        }

        String trimmed = text.strip();
        if (trimmed.isEmpty() || trimmed.charAt(0) != '/') {
            return Optional.empty();
        }

        int end = 0;
        while (end < trimmed.length() && !Character.isWhitespace(trimmed.charAt(end))) {
            end++;
        }
        String token = trimmed.substring(0, end);

        int at = token.indexOf('@');
        if (at >= 0) {
            if (at == 1 || at == token.length() - 1 || token.indexOf('@', at + 1) >= 0) {
                return Optional.empty();
            }
            token = token.substring(0, at);
        }

        String normalized = token.toLowerCase(Locale.ROOT);
        for (BotCommand command : values()) {
            if (command.command.equals(normalized)) {
                return Optional.of(command);
            }
        }
        return Optional.empty();
    }
}
