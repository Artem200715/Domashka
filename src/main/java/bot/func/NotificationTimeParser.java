package bot.func;

import java.time.DateTimeException;
import java.time.LocalTime;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Разбирает время, которое пользователь указал для ежедневных уведомлений. */
public final class NotificationTimeParser {

    private static final Pattern TIME = Pattern.compile(
            "^(\\d{1,2})(?:\\s*[:.\\- ]\\s*(\\d{1,2})|\\s*(?:ч|час|часа|часов)\\.?)?$");

    private NotificationTimeParser() {
    }

    /**
     * Понимает 9, 09, 9:30, 18:00, 18.00, 18-00, 18 00, 18ч, «в 18:30» и «к 9.30».
     *
     * @throws IllegalArgumentException если строку нельзя однозначно принять за время
     */
    public static LocalTime parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw invalidTime();
        }
        String value = raw.strip().toLowerCase(Locale.ROOT)
                .replaceFirst("^(?:в|к)\\s+", "");
        Matcher matcher = TIME.matcher(value);
        if (!matcher.matches()) {
            throw invalidTime();
        }
        try {
            int hour = Integer.parseInt(matcher.group(1));
            int minute = matcher.group(2) == null ? 0 : Integer.parseInt(matcher.group(2));
            return LocalTime.of(hour, minute);
        } catch (DateTimeException invalid) {
            throw invalidTime();
        }
    }

    private static IllegalArgumentException invalidTime() {
        return new IllegalArgumentException(
                "Не распознал время. Напишите, например, 09:30, 16:00, 18.00 или просто 18.");
    }
}
