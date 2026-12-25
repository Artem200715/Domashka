package bot.Domashka;

/**
 * Inline-действия бота. Тип payload определяет, какие данные несёт callback.
 */
public enum CallbackAction {
    MENU(PayloadType.NONE),
    ADD(PayloadType.NONE),
    ADD_SUBJECT(PayloadType.NONE),
    SAVE_PENDING(PayloadType.NONE),
    SET_DUE_TODAY(PayloadType.NONE),
    SET_DUE_TOMORROW(PayloadType.NONE),
    NO_DUE(PayloadType.NONE),
    EDIT_PENDING(PayloadType.NONE),
    CANCEL_PENDING(PayloadType.NONE),
    TODAY(PayloadType.NONE),
    TOMORROW(PayloadType.NONE),
    WEEK(PayloadType.NONE),
    DOM(PayloadType.NONE),
    SUBJECTS(PayloadType.NONE),
    SETTINGS(PayloadType.NONE),
    TOGGLE_NOTIFICATIONS(PayloadType.NONE),

    SELECT_SUBJECT(PayloadType.SUBJECT_ID),
    OPEN_SUBJECT(PayloadType.SUBJECT_ID),
    RENAME_SUBJECT(PayloadType.SUBJECT_ID),
    DELETE_SUBJECT(PayloadType.SUBJECT_ID),

    EDIT_HOMEWORK(PayloadType.HOMEWORK_ID),
    DELETE_HOMEWORK(PayloadType.HOMEWORK_ID),
    TOGGLE_DONE(PayloadType.HOMEWORK_ID),

    SET_TIMEZONE(PayloadType.TIMEZONE);

    /**
     * Тип payload, который должно нести действие.
     */
    public enum PayloadType {
        NONE,
        SUBJECT_ID,
        HOMEWORK_ID,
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
