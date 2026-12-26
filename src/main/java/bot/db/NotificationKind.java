package bot.db;

public enum NotificationKind {
    /** Напоминание за один день: старое имя оставлено для совместимости с базой. */
    DAY_BEFORE,
    DAY_BEFORE_2,
    DAY_BEFORE_3,
    DAY_BEFORE_4,
    DAY_BEFORE_5,
    DAY_BEFORE_6,
    MORNING_FALLBACK,
    DUE_DAY,
    EXPIRED;

    public static NotificationKind forLeadDays(int daysBefore) {
        return switch (daysBefore) {
            case 1 -> DAY_BEFORE;
            case 2 -> DAY_BEFORE_2;
            case 3 -> DAY_BEFORE_3;
            case 4 -> DAY_BEFORE_4;
            case 5 -> DAY_BEFORE_5;
            case 6 -> DAY_BEFORE_6;
            default -> throw new IllegalArgumentException("Напоминание можно поставить за 1-6 дней до срока");
        };
    }
}
