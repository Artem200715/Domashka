package bot.Domashka;

/**
 * Inline-действия бота. Тип payload определяет, какие данные несёт callback.
 */
public enum CallbackAction {
    MENU(PayloadType.NONE),
    ADD(PayloadType.NONE),
    ADD_SUBJECT(PayloadType.NONE),
    ADD_SUBJECT_ONLY(PayloadType.NONE),
    SAVE_PENDING(PayloadType.NONE),
    SET_DUE_TODAY(PayloadType.NONE),
    SET_DUE_TOMORROW(PayloadType.NONE),
    NO_DUE(PayloadType.NONE),
    EDIT_PENDING(PayloadType.NONE),
    EDIT_PENDING_DEADLINE(PayloadType.NONE),
    EDIT_PENDING_SUBJECT(PayloadType.NONE),
    CANCEL_PENDING(PayloadType.NONE),
    TODAY(PayloadType.NONE),
    TOMORROW(PayloadType.NONE),
    WEEK(PayloadType.NONE),
    DOM(PayloadType.NONE),
    SUBJECTS(PayloadType.NONE),
    SETTINGS(PayloadType.NONE),
    TOGGLE_NOTIFICATIONS(PayloadType.NONE),
    EDIT_TIMEZONE(PayloadType.NONE),
    EDIT_NOTIFICATION_TIME(PayloadType.NONE),
    MULTIPLE_REMINDERS(PayloadType.NONE),
    ALL_REMINDER_DAYS(PayloadType.NONE),
    ADMIN_PANEL(PayloadType.NONE),
    ADMIN_BROADCAST(PayloadType.NONE),
    ADMIN_DISABLE_NOTIFICATIONS(PayloadType.NONE),
    ADMIN_SEND_ALL_HOMEWORKS(PayloadType.NONE),
    COMPLETED(PayloadType.NONE),
    ALL_COMPLETED(PayloadType.NONE),

    SELECT_SUBJECT(PayloadType.SUBJECT_ID),
    OPEN_SUBJECT(PayloadType.SUBJECT_ID),
    RENAME_SUBJECT(PayloadType.SUBJECT_ID),
    DELETE_SUBJECT(PayloadType.SUBJECT_ID),
    OPEN_COMPLETED_SUBJECT(PayloadType.SUBJECT_ID),

    TOGGLE_DONE(PayloadType.HOMEWORK_ID),

    SUBJECTS_PAGE(PayloadType.PAGE_NUMBER),
    SUBJECTS_LIST_PAGE(PayloadType.PAGE_NUMBER),
    COMPLETED_SUBJECTS_PAGE(PayloadType.PAGE_NUMBER),

    SET_REMINDER_DAYS(PayloadType.DAY_NUMBER),
    SET_TIMEZONE(PayloadType.TIMEZONE);

    /**
     * Тип payload, который должно нести действие.
     */
    public enum PayloadType {
        NONE,
        SUBJECT_ID,
        HOMEWORK_ID,
        PAGE_NUMBER,
        DAY_NUMBER,
        TIMEZONE
    }

    private final PayloadType payloadType;

    CallbackAction(PayloadType payloadType) {
        this.payloadType = payloadType;
    }

    public PayloadType getPayloadType() {
        return payloadType;
    }
}
