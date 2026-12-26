package bot.func;

import java.time.DayOfWeek;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Разбирает последнюю строку ввода как срок, остальные строки сохраняет как описание. */
public final class HomeworkInputParser {
    private static final Map<String, DayOfWeek> DAYS = Map.ofEntries(
            Map.entry("понедельник", DayOfWeek.MONDAY), Map.entry("пн", DayOfWeek.MONDAY),
            Map.entry("вторник", DayOfWeek.TUESDAY), Map.entry("вт", DayOfWeek.TUESDAY),
            Map.entry("среда", DayOfWeek.WEDNESDAY), Map.entry("ср", DayOfWeek.WEDNESDAY),
            Map.entry("четверг", DayOfWeek.THURSDAY), Map.entry("чт", DayOfWeek.THURSDAY),
            Map.entry("пятница", DayOfWeek.FRIDAY), Map.entry("пт", DayOfWeek.FRIDAY),
            Map.entry("суббота", DayOfWeek.SATURDAY), Map.entry("сб", DayOfWeek.SATURDAY),
            Map.entry("воскресенье", DayOfWeek.SUNDAY), Map.entry("вс", DayOfWeek.SUNDAY));
    private static final Pattern TIME_WITH_MINUTES = Pattern.compile(
            "^(.*?)[\\s,]+(?:в\\s+|к\\s+)?(\\d{1,2})[:.\\-](\\d{2})$");
    private static final Pattern TIME_HOURS_ONLY = Pattern.compile(
            "^(.*?)[\\s,]+(?:в\\s+|к\\s+)?(\\d{1,2})$");

    public record Parsed(String description, LocalDate dueDate, LocalTime dueTime) { }

    /** Разобранная команда /add одним сообщением: предмет, описание и срок. */
    public record QuickAdd(String subjectName, String description, LocalDate dueDate, LocalTime dueTime) { }

    /** Срок сдачи: дата и необязательное время. */
    public record Deadline(LocalDate dueDate, LocalTime dueTime) { }

    private HomeworkInputParser() { }

    /**
     * Разбирает /add одной командой. Первая строка — /add и название предмета,
     * дальше описание, последняя строка — срок (разбирается тем же {@link #parse}).
     *
     * @return пустой Optional, если после /add нет названия предмета — тогда работает
     *         обычный пошаговый сценарий
     */
    public static Optional<QuickAdd> parseQuickAdd(String rawMessage, ZoneId zone) {
        if (rawMessage == null || rawMessage.isBlank()) return Optional.empty();
        String normalized = rawMessage.replace("\r\n", "\n").replace('\r', '\n');
        int firstBreak = normalized.indexOf('\n');
        String firstLine = (firstBreak < 0 ? normalized : normalized.substring(0, firstBreak)).strip();
        int commandEnd = 0;
        while (commandEnd < firstLine.length() && !Character.isWhitespace(firstLine.charAt(commandEnd))) commandEnd++;
        if (commandEnd == firstLine.length()) return Optional.empty();

        String subjectName = firstLine.substring(commandEnd).strip();
        if (subjectName.isEmpty()) return Optional.empty();
        if (subjectName.length() > 100) {
            throw new IllegalArgumentException("Название предмета не должно превышать 100 символов");
        }
        if (firstBreak < 0) {
            throw new IllegalArgumentException(
                    "После /add укажите предмет в первой строке, затем описание и срок отдельной последней строкой.");
        }

        Parsed parsed = parse(normalized.substring(firstBreak + 1), zone);
        return Optional.of(new QuickAdd(subjectName, parsed.description(), parsed.dueDate(), parsed.dueTime()));
    }

    public static Parsed parse(String raw, ZoneId zone) {
        if (raw == null || raw.isBlank()) throw new IllegalArgumentException("Введите описание домашки и срок последней строкой.");
        String normalized = raw.replace("\r\n", "\n").replace('\r', '\n');
        int lastBreak = normalized.lastIndexOf('\n');
        String lastLine = (lastBreak < 0 ? normalized : normalized.substring(lastBreak + 1)).strip();
        String description = (lastBreak < 0 ? "" : normalized.substring(0, lastBreak)).strip();
        if (lastBreak < 0) {
            throw new IllegalArgumentException("Добавьте срок отдельной последней строкой (например: завтра, 20.12 или без срока).");
        }
        if (description.isBlank()) throw new IllegalArgumentException("Описание домашки не должно быть пустым.");
        Deadline deadline = parseDeadline(lastLine, LocalDateTime.now(zone));
        return new Parsed(description, deadline.dueDate(), deadline.dueTime());
    }

    private static Deadline parseDeadline(String value, LocalDateTime now) {
        LocalDate today = now.toLocalDate();
        String s = value.toLowerCase(Locale.ROOT).strip();
        Deadline deadline;
        try {
            deadline = new Deadline(parseDate(s, today), null);
        } catch (IllegalArgumentException withoutTime) {
            Matcher matcher = TIME_WITH_MINUTES.matcher(s);
            if (!matcher.matches() && !(matcher = TIME_HOURS_ONLY.matcher(s)).matches()) {
                throw withoutTime;
            }

            LocalTime dueTime;
            try {
                int hour = Integer.parseInt(matcher.group(2));
                int minute = matcher.groupCount() < 3 || matcher.group(3) == null
                        ? 0 : Integer.parseInt(matcher.group(3));
                dueTime = LocalTime.of(hour, minute);
            } catch (DateTimeException invalidTime) {
                throw invalidTime();
            }

            String datePart = matcher.group(1).strip();
            LocalDate dueDate = parseDate(datePart, today);
            if (dueDate == null) {
                throw new IllegalArgumentException("Время можно указать только вместе с датой, а не с «без срока».");
            }
            deadline = new Deadline(dueDate, dueTime);
        }
        validateNotPast(deadline, now);
        return deadline;
    }

    private static void validateNotPast(Deadline deadline, LocalDateTime now) {
        if (deadline.dueDate() == null) return;
        LocalTime dueTime = deadline.dueTime() == null ? LocalTime.MAX : deadline.dueTime();
        if (LocalDateTime.of(deadline.dueDate(), dueTime).isBefore(now)) {
            throw new IllegalArgumentException("Срок должен быть не раньше текущего времени.");
        }
    }

    /**
     * Разбирает срок отдельным сообщением: дату и необязательное время.
     * Поддерживает те же форматы, что и последняя строка описания.
     */
    public static Deadline parseDeadline(String raw, ZoneId zone) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Введите срок сдачи или нажмите «Пропустить».");
        }
        return parseDeadline(raw.strip(), LocalDateTime.now(zone));
    }

    private static LocalDate parseDate(String value, LocalDate today) {
        String s = value.toLowerCase(Locale.ROOT).strip();
        if (s.equals("без срока") || s.equals("без даты") || s.equals("нет срока")) return null;
        if (s.equals("сегодня")) return today;
        if (s.equals("завтра")) return today.plusDays(1);
        if (s.equals("послезавтра") || s.equals("после завтра")) return today.plusDays(2);
        DayOfWeek day = DAYS.get(s);
        if (day != null) return today.with(TemporalAdjusters.next(day));
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("^(\\d{1,2})[.-]\\s*(\\d{1,2})(?:[.-]\\s*(\\d{2}|\\d{4}))?$")
                .matcher(s);
        if (!matcher.matches()) throw invalidDate();
        try {
            int d = Integer.parseInt(matcher.group(1));
            int month = Integer.parseInt(matcher.group(2));
            String yearPart = matcher.group(3);
            int year = yearPart == null ? today.getYear() : Integer.parseInt(yearPart);
            if (yearPart != null && yearPart.length() == 2) year += 2000;
            LocalDate parsed = LocalDate.of(year, month, d);
            if (yearPart == null && parsed.isBefore(today)) parsed = parsed.plusYears(1);
            return parsed;
        } catch (java.time.DateTimeException | NumberFormatException invalid) {
            throw invalidDate();
        }
    }

    private static IllegalArgumentException invalidDate() {
        return new IllegalArgumentException("Не распознал срок. Используйте «сегодня», «завтра», «послезавтра», день недели, 20.12, 20.12.2027 или «без срока»; время можно добавить после даты: 18:00, 18.00, 18-00 или 18.");
    }

    private static IllegalArgumentException invalidTime() {
        return new IllegalArgumentException("Не распознал время. Укажите его после даты: 18:00, 18.00, 18-00 или 18.");
    }
}
