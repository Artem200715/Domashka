package bot.Domashka;

import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Данные inline-кнопки: действие и его payload.
 *
 * <p>Формат {@link #encode()}: {@code action_name_lower} для действий без payload
 * и {@code action_name_lower:payload} для остальных. Для ID payload хранится
 * в десятичном виде без ведущих нулей, для {@link CallbackAction#SET_TIMEZONE} -
 * идентификатор часового пояса IANA. Закодированное значение занимает не больше
 * 64 байт UTF-8.</p>
 *
 * @param action действие кнопки
 * @param payload значение для действия: {@code null} для {@link CallbackAction.PayloadType#NONE},
 *                положительный ID или IANA-идентификатор часового пояса
 */
public record CallbackData(CallbackAction action, String payload) {

    public static final int MAX_ENCODED_BYTES = 64;

    private static final Set<String> AVAILABLE_ZONE_IDS = Set.copyOf(ZoneId.getAvailableZoneIds());
    private static final Map<String, CallbackAction> ACTIONS_BY_TOKEN = actionsByToken();

    public CallbackData {
        if (action == null) {
            throw new IllegalArgumentException("Действие callback обязательно");
        }

        switch (action.getPayloadType()) {
            case NONE -> {
                if (payload != null) {
                    throw new IllegalArgumentException("Действие " + action + " не принимает payload");
                }
            }
            case SUBJECT_ID, HOMEWORK_ID, PAGE_NUMBER -> {
                if (!isCanonicalPositiveId(payload)) {
                    throw new IllegalArgumentException("Действие " + action + " требует положительное число в payload");
                }
            }
            case DAY_NUMBER -> {
                if (!isCanonicalPositiveId(payload)) {
                    throw new IllegalArgumentException("Действие " + action + " требует число дней от 1 до 6");
                }
                long days = Long.parseLong(payload);
                if (days < 1 || days > 6) {
                    throw new IllegalArgumentException("Действие " + action + " требует число дней от 1 до 6");
                }
            }
            case TIMEZONE -> {
                if (payload == null || payload.isEmpty()) {
                    throw new IllegalArgumentException("Действие " + action + " требует непустой часовой пояс");
                }
                if (!AVAILABLE_ZONE_IDS.contains(payload)) {
                    throw new IllegalArgumentException("Неизвестный часовой пояс IANA: " + payload);
                }
            }
        }

        if (encode(action, payload).getBytes(StandardCharsets.UTF_8).length > MAX_ENCODED_BYTES) {
            throw new IllegalArgumentException(
                    "Закодированный callback не должен превышать " + MAX_ENCODED_BYTES + " байт UTF-8");
        }
    }

    /**
     * Создаёт данные для действия без payload.
     *
     * @throws IllegalArgumentException если действие требует payload
     */
    public static CallbackData of(CallbackAction action) {
        requireAction(action);
        if (action.getPayloadType() != CallbackAction.PayloadType.NONE) {
            throw new IllegalArgumentException("Действие " + action + " требует payload");
        }
        return new CallbackData(action, null);
    }

    /**
     * Создаёт данные для действия с ID предмета или задания.
     *
     * @throws IllegalArgumentException если действие не принимает ID или {@code id <= 0}
     */
    public static CallbackData of(CallbackAction action, long id) {
        requireAction(action);
        if (!acceptsId(action)) {
            throw new IllegalArgumentException("Действие " + action + " не принимает ID");
        }
        if (id <= 0) {
            throw new IllegalArgumentException("ID должен быть больше нуля");
        }
        return new CallbackData(action, Long.toString(id));
    }

    /**
     * Создаёт данные для действия со строковым payload.
     *
     * <p>Для ID-действий строка должна быть канонической записью положительного
     * числа, для {@link CallbackAction#SET_TIMEZONE} - известным IANA-идентификатором.</p>
     *
     * @throws IllegalArgumentException если payload не подходит действию
     */
    public static CallbackData of(CallbackAction action, String value) {
        requireAction(action);
        if (action.getPayloadType() == CallbackAction.PayloadType.NONE) {
            throw new IllegalArgumentException("Действие " + action + " не принимает payload");
        }
        return new CallbackData(action, value);
    }

    /**
     * Кодирует данные для поля callback_data кнопки Telegram.
     */
    public String encode() {
        return encode(action, payload);
    }

    /**
     * Разбирает закодированные данные inline-кнопки.
     *
     * @param encoded строка из callback_data
     * @return данные кнопки или {@link Optional#empty()} для некорректного значения
     */
    public static Optional<CallbackData> parse(String encoded) {
        if (encoded == null || encoded.isEmpty()
                || encoded.getBytes(StandardCharsets.UTF_8).length > MAX_ENCODED_BYTES) {
            return Optional.empty();
        }

        int separator = encoded.indexOf(':');
        String token = separator < 0 ? encoded : encoded.substring(0, separator);
        CallbackAction action = ACTIONS_BY_TOKEN.get(token);
        if (action == null) {
            return Optional.empty();
        }

        if (action.getPayloadType() == CallbackAction.PayloadType.NONE) {
            return separator < 0 ? Optional.of(new CallbackData(action, null)) : Optional.empty();
        }
        if (separator < 0) {
            return Optional.empty();
        }

        try {
            return Optional.of(new CallbackData(action, encoded.substring(separator + 1)));
        } catch (IllegalArgumentException invalidPayload) {
            return Optional.empty();
        }
    }

    public CallbackAction getAction() {
        return action;
    }

    public String getPayload() {
        return payload;
    }

    /**
     * Возвращает положительное число из payload: ID предмета/задания или номер страницы.
     *
     * @throws IllegalStateException если действие не несёт ID
     */
    public long longPayload() {
        if (!acceptsId(action)) {
            throw new IllegalStateException("Действие " + action + " не несёт ID");
        }
        return Long.parseLong(payload);
    }

    private static void requireAction(CallbackAction action) {
        if (action == null) {
            throw new IllegalArgumentException("Действие callback обязательно");
        }
    }

    private static boolean acceptsId(CallbackAction action) {
        return action.getPayloadType() == CallbackAction.PayloadType.SUBJECT_ID
                || action.getPayloadType() == CallbackAction.PayloadType.HOMEWORK_ID
                || action.getPayloadType() == CallbackAction.PayloadType.PAGE_NUMBER
                || action.getPayloadType() == CallbackAction.PayloadType.DAY_NUMBER;
    }

    private static boolean isCanonicalPositiveId(String value) {
        if (value == null || value.isEmpty() || value.charAt(0) < '1' || value.charAt(0) > '9') {
            return false;
        }
        for (int i = 1; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        try {
            Long.parseLong(value);
            return true;
        } catch (NumberFormatException tooLarge) {
            return false;
        }
    }

    private static String encode(CallbackAction action, String payload) {
        String token = action.name().toLowerCase(Locale.ROOT);
        return payload == null ? token : token + ":" + payload;
    }

    private static Map<String, CallbackAction> actionsByToken() {
        Map<String, CallbackAction> result = new HashMap<>();
        for (CallbackAction action : CallbackAction.values()) {
            result.put(action.name().toLowerCase(Locale.ROOT), action);
        }
        return Map.copyOf(result);
    }
}
