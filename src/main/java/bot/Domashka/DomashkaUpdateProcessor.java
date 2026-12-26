package bot.Domashka;

import bot.db.Chat;
import bot.db.Homework;
import bot.db.HomeworkCompletion;
import bot.db.Subject;
import bot.db.User;
import bot.func.AdminService;
import bot.func.DialogSession;
import bot.func.DialogSessionStore;
import bot.func.HomeworkInputParser;
import bot.func.HomeworkService;
import bot.func.NotificationService;
import bot.func.NotificationTimeParser;
import bot.func.SpaceService;
import bot.func.SubjectService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.meta.api.methods.AnswerCallbackQuery;
import org.telegram.telegrambots.meta.api.methods.ParseMode;
import org.telegram.telegrambots.meta.api.methods.groupadministration.GetChatMember;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.DeleteMessage;
import org.telegram.telegrambots.meta.api.methods.updatingmessages.EditMessageText;
import org.telegram.telegrambots.meta.api.objects.chatmember.ChatMember;
import org.telegram.telegrambots.meta.api.objects.message.MaybeInaccessibleMessage;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.ForceReplyKeyboard;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.InlineKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardButton;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.InlineKeyboardRow;
import org.telegram.telegrambots.meta.generics.TelegramClient;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class DomashkaUpdateProcessor {
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm");
    private static final InlineKeyboardMarkup EMPTY_KEYBOARD = new InlineKeyboardMarkup(List.of());
    private static final int SUBJECT_COLUMNS = 3;
    private static final int SUBJECTS_FIRST_PAGE = 7;
    private static final int SUBJECTS_NEXT_PAGE = 6;
    private static final int COMPLETED_SUBJECTS_PAGE_SIZE = 6;
    private static final Duration GROUP_DIALOG_TTL = Duration.ofMinutes(1);
    private static final List<TimeZoneOption> TIME_ZONE_OPTIONS = List.of(
            new TimeZoneOption(-1, "Europe/Kaliningrad"),
            new TimeZoneOption(0, "Europe/Moscow"),
            new TimeZoneOption(1, "Europe/Samara"),
            new TimeZoneOption(2, "Asia/Yekaterinburg"),
            new TimeZoneOption(3, "Asia/Omsk"),
            new TimeZoneOption(4, "Asia/Krasnoyarsk"),
            new TimeZoneOption(5, "Asia/Irkutsk"),
            new TimeZoneOption(6, "Asia/Yakutsk"),
            new TimeZoneOption(7, "Asia/Vladivostok"),
            new TimeZoneOption(8, "Asia/Magadan"),
            new TimeZoneOption(9, "Asia/Kamchatka"));
    private final Set<CardKey> datedCards = ConcurrentHashMap.newKeySet();
    private final Set<CardKey> subjectGroupedCards = ConcurrentHashMap.newKeySet();
    private final Map<ListContextKey, NumberedHomeworkList> numberedLists = new ConcurrentHashMap<>();
    private final ThreadLocal<GroupMove> groupMove = new ThreadLocal<>();

    /** Карточки заданий, у которых дата срока уже вынесена в заголовок над списком. */
    private record CardKey(long chatId, int messageId) { }
    private static final class GroupMove {
        private Integer lastMessageId;
    }
    private record TimeZoneOption(int mskOffset, String zoneId) { }
    private record ListContextKey(long chatId, long userId) { }
    private record NumberedHomeworkList(HomeworkListView view, LocalDate date, Long subjectId,
                                        int messageId, List<Long> homeworkIds) { }
    private record SendAllResult(int users, int chats, int errors) { }

    private enum HomeworkListView {
        TODAY, TOMORROW, WEEK, ALL, SUBJECT, COMPLETED_SUBJECT, ALL_COMPLETED
    }

    private final TelegramClient telegramClient;
    private final SpaceService spaceService;
    private final SubjectService subjectService;
    private final HomeworkService homeworkService;
    private final NotificationService notificationService;
    private final DialogSessionStore sessions;
    private final AdminService adminService;
    private final long adminChatId;

    public DomashkaUpdateProcessor(TelegramClient telegramClient, SpaceService spaceService,
                                   SubjectService subjectService, HomeworkService homeworkService,
                                   NotificationService notificationService, DialogSessionStore sessions,
                                   AdminService adminService,
                                   @Value("${bot.admin.chat-id:1635399717}") long adminChatId) {
        this.telegramClient = telegramClient;
        this.spaceService = spaceService;
        this.subjectService = subjectService;
        this.homeworkService = homeworkService;
        this.notificationService = notificationService;
        this.sessions = sessions;
        this.adminService = adminService;
        this.adminChatId = adminChatId;
    }

    public void process(Update update) {
        if (update == null) return;
        try {
            if (update.hasCallbackQuery()) {
                handleCallback(update);
            } else if (update.hasMessage()) {
                handleMessage(update.getMessage());
            }
        } catch (Exception exception) {
            long chatId = extractChatId(update);
            if (chatId != 0) {
                String message = exception instanceof IllegalArgumentException && exception.getMessage() != null
                        ? exception.getMessage() : "Не получилось выполнить действие. Попробуйте ещё раз.";
                try { send(chatId, escapeHtml(message)); }
                catch (Exception ignored) { }
            }
        }
    }

    private void handleMessage(Message message) throws Exception {
        if (message == null || message.getFrom() == null || message.getChat() == null) return;
        long chatId = message.getChatId();
        long userId = message.getFrom().getId();
        boolean group = isGroup(message);
        String text = message.getText();
        if (text == null || text.isBlank()) return;

        groupMove.remove();
        Optional<BotCommand> command = BotCommand.from(text);
        if (command.isPresent() && command.get() == BotCommand.HELP) {
            send(chatId, helpText(group));
            return;
        }
        DialogSession session = sessions.get(chatId, userId);
        if (group && session.getState() == DialogState.IDLE && !isRelevantGroupMessage(message)) return;
        if (group) expireGroupDialogs(chatId);
        if (command.isPresent()) {
            Integer promptMessageId = session.getPromptMessageId();
            Integer dialogMessageId = session.getMessageId();
            Integer navigationMessageId = session.getNavigationMessageId();
            boolean dialogActive = session.getState() != DialogState.IDLE;
            Integer navigationEditMessageId = dialogActive ? dialogMessageId : navigationMessageId;
            if (navigationEditMessageId == null) navigationEditMessageId = navigationMessageId;
            session.reset();
            if (!Objects.equals(promptMessageId, navigationEditMessageId)) {
                deleteMessage(chatId, promptMessageId);
            }
            if (dialogActive && !Objects.equals(dialogMessageId, navigationEditMessageId)) {
                deleteMessage(chatId, dialogMessageId);
            }
            if (navigationMessageId != null
                    && !Objects.equals(navigationMessageId, navigationEditMessageId)) {
                deleteMessage(chatId, navigationMessageId);
            }
            groupMove.set(new GroupMove());
            try {
                handleCommand(message, command.get(), navigationEditMessageId);
            } finally {
                groupMove.remove();
            }
            return;
        }
        if (session.getState() == DialogState.IDLE) {
            if (group) {
                if (message.getEntities() != null && message.getEntities().stream().anyMatch(e -> "mention".equals(e.getType()))) {
                    send(chatId, "Я здесь! Команды можно посмотреть в /help.");
                }
                return;
            }
            GroupMove move = new GroupMove();
            groupMove.set(move);
            try {
                if (tryHandleHomeworkNumbers(message, false)) {
                    if (move.lastMessageId != null) {
                        rememberNavigationMessage(chatId, userId, false, move.lastMessageId);
                    }
                    return;
                }
                Integer oldNavigationMessageId = session.getNavigationMessageId();
                if (oldNavigationMessageId != null) {
                    sessions.clearNavigationMessage(chatId, oldNavigationMessageId);
                    deleteMessage(chatId, oldNavigationMessageId);
                }
                clearNumberedList(chatId, userId);
                session.setNavigationMessageId(null);
                showNavigationMessage(chatId, userId, false, null,
                        mainMenuText(), menuKeyboard(false, userId));
                return;
            } finally {
                groupMove.remove();
            }
        }
        boolean keepMessage = keepsMessageWhileEditing(session.getState());
        if (!keepMessage) groupMove.set(new GroupMove());
        try {
            handleDialogMessage(message, session, group);
        } finally {
            groupMove.remove();
        }
    }

    private void handleCommand(Message message, BotCommand command,
                               Integer navigationEditMessageId) throws Exception {
        long chatId = message.getChatId();
        long telegramUserId = message.getFrom().getId();
        boolean group = isGroup(message);
        User user = spaceService.getOrCreateUser(telegramUserId, message.getFrom().getUserName());
        Chat chat = group ? spaceService.getOrCreateChat(chatId, message.getChat().getTitle()) : null;
        if (command != BotCommand.TODAY && command != BotCommand.TOMORROW
                && command != BotCommand.WEEK && command != BotCommand.DOM) {
            clearNumberedList(chatId, telegramUserId);
        }

        switch (command) {
            case START -> showNavigationMessage(chatId, telegramUserId, group,
                    navigationEditMessageId, startText(group), backKeyboard());
            case RESTART -> {
                sessions.get(chatId, telegramUserId).reset();
                showNavigationMessage(chatId, telegramUserId, group, navigationEditMessageId,
                        "Бот перезапущен. Начнём заново.\n\n" + mainMenuText(),
                        menuKeyboard(group, telegramUserId));
            }
            case HELP -> send(chatId, helpText(group));
            case MENU -> {
                if (group) {
                    sessions.clearNavigationMessage(chatId, navigationEditMessageId);
                    deleteMessage(chatId, navigationEditMessageId);
                    showNavigationMessage(chatId, telegramUserId, true, null,
                            mainMenuText(), menuKeyboard(true, telegramUserId));
                } else {
                    showNavigationMessage(chatId, telegramUserId, false,
                            navigationEditMessageId, mainMenuText(), menuKeyboard(false, telegramUserId));
                }
            }
            case ADD -> {
                if (group && !isGroupAdmin(chatId, telegramUserId)) {
                    send(chatId, "Добавлять задания в группе могут только администраторы.");
                    return;
                }
                DialogSession session = sessions.get(chatId, telegramUserId);
                Optional<HomeworkInputParser.QuickAdd> quickAdd =
                        HomeworkInputParser.parseQuickAdd(message.getText(), zone(user, chat));
                if (quickAdd.isPresent()) {
                    HomeworkInputParser.QuickAdd input = quickAdd.get();
                    session.reset();
                    session.setSubjectName(input.subjectName());
                    session.setDescription(input.description());
                    session.setDueDate(input.dueDate());
                    session.setDueTime(input.dueTime());
                    session.setState(DialogState.ADD_WAIT_CONFIRM);
                    if (navigationEditMessageId != null) {
                        Integer delivered = edit(chatId, navigationEditMessageId,
                                addConfirmationText(session), addConfirmationKeyboard());
                        if (delivered != null) session.setMessageId(delivered);
                    } else {
                        showAddConfirmation(chatId, session);
                    }
                    return;
                }
                session.reset();
                session.setState(DialogState.ADD_WAIT_HOMEWORK_TEXT);
                startDescriptionPrompt(chatId, session, group, navigationEditMessageId);
            }
            case TODAY -> rememberNavigationMessage(chatId, telegramUserId, group,
                    showTasks(chatId, user, chat, LocalDate.now(zone(user, chat)),
                            "Задания на сегодня", navigationEditMessageId, HomeworkListView.TODAY));
            case TOMORROW -> rememberNavigationMessage(chatId, telegramUserId, group,
                    showTasks(chatId, user, chat, LocalDate.now(zone(user, chat)).plusDays(1),
                            "Задания на завтра", navigationEditMessageId, HomeworkListView.TOMORROW));
            case WEEK -> rememberNavigationMessage(chatId, telegramUserId, group,
                    showWeek(chatId, user, chat, navigationEditMessageId));
            case DOM -> rememberNavigationMessage(chatId, telegramUserId, group,
                    showAll(chatId, user, chat, navigationEditMessageId));
            case SUBJECTS -> rememberNavigationMessage(chatId, telegramUserId, group,
                    showSubjects(chatId, user, chat, navigationEditMessageId));
            case SETTINGS -> rememberNavigationMessage(chatId, telegramUserId, group,
                    showSettings(chatId, user, chat, navigationEditMessageId));
        }
    }

    private void handleDialogMessage(Message message, DialogSession session, boolean group) throws Exception {
        long chatId = message.getChatId();
        long userId = message.getFrom().getId();
        if (group && !isGroupAdmin(chatId, userId)
                && (session.getState() == DialogState.ADD_WAIT_SUBJECT_NAME
                || session.getState() == DialogState.EDIT_WAIT_SUBJECT_NAME)) {
            session.reset();
            send(chatId, "Добавлять задания в группе могут только администраторы.");
            return;
        }
        switch (session.getState()) {
            case ADD_WAIT_SUBJECT_NAME -> handleNewSubjectName(message, session, group, false);
            case EDIT_WAIT_SUBJECT_NAME -> handleNewSubjectName(message, session, group, true);
            case ADD_WAIT_HOMEWORK_TEXT -> {
                User user = spaceService.getOrCreateUser(userId, message.getFrom().getUserName());
                Chat chat = group ? spaceService.getOrCreateChat(chatId, message.getChat().getTitle()) : null;
                session.setDescription(message.getText().strip());
                session.setSubjectId(null);
                session.setSubjectName(null);
                session.setDueDate(null);
                session.setDueTime(null);
                session.setState(DialogState.ADD_WAIT_SUBJECT);
                showSubjectPicker(chatId, user, chat, session.getMessageId(), 1, true);
            }
            case ADD_WAIT_DEADLINE, EDIT_WAIT_DEADLINE -> {
                HomeworkInputParser.Deadline deadline;
                try {
                    deadline = HomeworkInputParser.parseDeadline(message.getText(), currentZone(message));
                } catch (IllegalArgumentException invalidDeadline) {
                    Integer failedPromptId = session.getMessageId();
                    String retry = escapeHtml(invalidDeadline.getMessage()) + "\nПопробуйте указать срок ещё раз или нажмите «Пропустить».";
                    if (failedPromptId != null) {
                        Integer delivered = edit(chatId, failedPromptId, retry, deadlineKeyboard());
                        if (delivered != null) session.setMessageId(delivered);
                    } else {
                        Message retryMessage = send(chatId, retry, deadlineKeyboard());
                        if (retryMessage != null) session.setMessageId(retryMessage.getMessageId());
                    }
                    return;
                }
                session.setDueDate(deadline.dueDate());
                session.setDueTime(deadline.dueTime());
                session.setState(DialogState.ADD_WAIT_CONFIRM);
                Integer editMessageId = session.getMessageId();
                if (editMessageId != null) {
                    Integer delivered = edit(chatId, editMessageId, addConfirmationText(session),
                            addConfirmationKeyboard());
                    if (delivered != null) session.setMessageId(delivered);
                } else {
                    showAddConfirmation(chatId, session);
                }
            }
            case ADD_WAIT_DESCRIPTION -> {
                Integer promptMessageId = session.getPromptMessageId();
                session.setDescription(message.getText().strip());
                session.setState(DialogState.ADD_WAIT_CONFIRM);
                session.setPromptMessageId(null);
                if (group) deleteMessage(chatId, promptMessageId);
                Integer editMessageId = session.getMessageId();
                if (editMessageId != null) {
                    Integer delivered = edit(chatId, editMessageId, addConfirmationText(session),
                            addConfirmationKeyboard());
                    if (delivered != null) session.setMessageId(delivered);
                } else {
                    showAddConfirmation(chatId, session);
                }
            }
            case SUBJECT_ADD_WAIT_NAME -> {
                User user = spaceService.getOrCreateUser(userId, message.getFrom().getUserName());
                Chat chat = group ? spaceService.getOrCreateChat(chatId, message.getChat().getTitle()) : null;
                Subject subject;
                boolean existed;
                try {
                    String subjectName = message.getText().strip();
                    existed = group
                            ? subjectService.groupSubjectExists(chat, subjectName)
                            : subjectService.personalSubjectExists(user, subjectName);
                    subject = group
                            ? subjectService.findOrCreateGroup(chat, subjectName)
                            : subjectService.findOrCreatePersonal(user, subjectName);
                } catch (IllegalArgumentException invalidName) {
                    Integer failedPromptId = session.getMessageId();
                    String retry = escapeHtml(invalidName.getMessage()) + "\nПопробуйте ещё раз.";
                    Integer delivered = failedPromptId != null
                            ? edit(chatId, failedPromptId, retry,
                            backToSubjectsKeyboard(CallbackAction.SUBJECTS))
                            : null;
                    if (delivered == null) {
                        Message sent = send(chatId, retry,
                                backToSubjectsKeyboard(CallbackAction.SUBJECTS));
                        delivered = sent == null ? null : sent.getMessageId();
                    }
                    if (delivered != null) session.setMessageId(delivered);
                    return;
                }
                Integer editMessageId = session.getMessageId();
                session.reset();
                String notice = existed ? "Этот предмет уже есть в списке." : null;
                if (chat != null) {
                    Integer delivered = showGroupSubjectsList(chatId, chat, editMessageId, notice);
                    rememberNavigationMessage(chatId, userId, group, delivered);
                } else if (editMessageId != null) {
                    List<Subject> subjects = chat == null ? subjectService.getPersonalSubjects(user) : subjectService.getGroupSubjects(chat);
                    Integer delivered = showSubjectPicker(chatId, user, chat, editMessageId,
                            subjectPageFor(subjects, subject.getId()), false, notice);
                    rememberNavigationMessage(chatId, userId, group, delivered);
                } else {
                    Integer delivered = showSubjectPicker(chatId, user, chat, null, 1, false, notice);
                    rememberNavigationMessage(chatId, userId, group, delivered);
                }
            }
            case SUBJECT_RENAME_WAIT_NAME -> {
                // Rename is handled after validating the subject in the callback flow.
                send(chatId, "Сначала выберите предмет из списка.");
                session.reset();
            }
            case SETTINGS_WAIT_NOTIFICATION_TIME -> handleNotificationTimeInput(message, session, group);
            case ADMIN_WAIT_BROADCAST_TEXT -> handleAdminBroadcast(message, session, group);
            default -> { }
        }
    }

    private void handleNewSubjectName(Message message, DialogSession session,
                                      boolean group, boolean editing) throws Exception {
        long chatId = message.getChatId();
        long userId = message.getFrom().getId();
        User user = spaceService.getOrCreateUser(userId, message.getFrom().getUserName());
        Chat chat = group ? spaceService.getOrCreateChat(chatId, message.getChat().getTitle()) : null;
        String subjectName = message.getText().strip();
        Subject subject;
        boolean existed;
        try {
            existed = group
                    ? subjectService.groupSubjectExists(chat, subjectName)
                    : subjectService.personalSubjectExists(user, subjectName);
            subject = group
                    ? subjectService.findOrCreateGroup(chat, subjectName)
                    : subjectService.findOrCreatePersonal(user, subjectName);
        } catch (IllegalArgumentException invalidName) {
            Integer failedPromptId = session.getMessageId();
            String retry = escapeHtml(invalidName.getMessage()) + "\nПопробуйте ещё раз.";
            Integer delivered = failedPromptId != null
                    ? edit(chatId, failedPromptId, retry, backKeyboard())
                    : null;
            if (delivered == null) {
                Message sent = send(chatId, retry, backKeyboard());
                delivered = sent == null ? null : sent.getMessageId();
            }
            if (delivered != null) session.setMessageId(delivered);
            return;
        }
        session.setSubjectId(subject.getId());
        session.setSubjectName(subject.getName());
        if (editing) {
            session.setState(DialogState.ADD_WAIT_CONFIRM);
            Integer editMessageId = session.getMessageId();
            if (editMessageId != null) {
                Integer delivered = edit(chatId, editMessageId, addConfirmationText(session),
                        addConfirmationKeyboard());
                if (delivered != null) session.setMessageId(delivered);
            } else {
                showAddConfirmation(chatId, session);
            }
        } else {
            session.setState(DialogState.ADD_WAIT_DEADLINE);
            requestDeadline(chatId, session, group, session.getMessageId(),
                    existed ? "Этот предмет уже есть в списке." : null);
        }
    }

    private void showAddConfirmation(long chatId, DialogSession session) throws Exception {
        Message sent = send(chatId, addConfirmationText(session), addConfirmationKeyboard());
        if (sent != null) session.setMessageId(sent.getMessageId());
    }

    private String addConfirmationText(DialogSession session) {
        return heading("Проверьте задание 👀") + "\n"
                + "<b>Предмет:</b> " + escapeHtml(session.getSubjectName()) + "\n"
                + "<b>Задание:</b>\n" + quoteTaskDescription(escapeHtml(session.getDescription())) + "\n"
                + "<b>Сдать до:</b> " + escapeHtml(dueLabel(session.getDueDate(), session.getDueTime()));
    }

    private InlineKeyboardMarkup addConfirmationKeyboard() {
        return new InlineKeyboardMarkup(List.of(
                new InlineKeyboardRow(button("Сохранить ✅", CallbackAction.SAVE_PENDING)),
                new InlineKeyboardRow(
                        button("Изменить задание", CallbackAction.EDIT_PENDING),
                        button("Изменить срок", CallbackAction.EDIT_PENDING_DEADLINE)),
                new InlineKeyboardRow(
                        button("Изменить предмет", CallbackAction.EDIT_PENDING_SUBJECT),
                        button("Отменить", CallbackAction.CANCEL_PENDING))));
    }

    private void startDescriptionPrompt(long chatId, DialogSession session, boolean group,
                                        Integer editMessageId) throws Exception {
        String prompt = "Напишите задание одним сообщением. Если нужно, используйте несколько строк.";
        Integer delivered;
        if (editMessageId != null) {
            delivered = edit(chatId, editMessageId, prompt, backKeyboard());
        } else {
            Message sent = send(chatId, prompt, backKeyboard());
            delivered = sent == null ? null : sent.getMessageId();
        }
        if (delivered != null) session.setMessageId(delivered);
    }

    private void requestDeadline(long chatId, DialogSession session, boolean group,
                                 Integer editMessageId, String notice) throws Exception {
        String prompt = "<b>Когда нужно сдать задание?</b> Укажите дату и, если нужно, время. Например: завтра 18:00, послезавтра, 26-12, пятница или 25.12.2026 09:30. Если срок не указан, нажмите «Пропустить».";
        if (notice != null) prompt = escapeHtml(notice) + "\n\n" + prompt;
        if (editMessageId != null) {
            Integer delivered = edit(chatId, editMessageId, prompt, deadlineKeyboard());
            session.setMessageId(delivered != null ? delivered : editMessageId);
        } else {
            Message sent = send(chatId, prompt, deadlineKeyboard());
            if (sent != null) session.setMessageId(sent.getMessageId());
        }
    }

    private InlineKeyboardMarkup deadlineKeyboard() {
        return new InlineKeyboardMarkup(List.of(
                new InlineKeyboardRow(button("Пропустить", CallbackAction.NO_DUE), menuButton())));
    }

    private String dueLabel(LocalDate dueDate, LocalTime dueTime) {
        if (dueDate == null) return "Без срока";
        String date = dueDate.format(DATE_FORMAT);
        return dueTime == null ? date : date + " " + dueTime.format(TIME_FORMAT);
    }

    private static String escapeHtml(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String heading(String value) {
        return "<b>" + escapeHtml(value) + "</b>";
    }

    private void handleCallback(Update update) throws Exception {
        groupMove.remove();
        var callback = update.getCallbackQuery();
        if (callback.getMessage() == null || callback.getFrom() == null) return;
        long chatId = callback.getMessage().getChatId();
        long userId = callback.getFrom().getId();
        CallbackData data = CallbackData.parse(callback.getData()).orElse(null);
        if (data == null) {
            answerCallback(callback.getId(), "Не удалось распознать действие.");
            return;
        }
        MaybeInaccessibleMessage message = callback.getMessage();
        Integer messageId = message.getMessageId();
        boolean group = isGroup(message);
        DialogSession session = sessions.get(chatId, userId);
        if (group) {
            expireGroupDialogs(chatId);
            List<DialogSessionStore.ActiveDialog> activeDialogs = sessions.findActiveGroup(chatId);
            DialogSessionStore.ActiveDialog activeMessageOwner = activeDialogs.stream()
                    .filter(dialog -> Objects.equals(dialog.session().getMessageId(), messageId))
                    .findFirst().orElse(null);
            DialogSessionStore.ActiveDialog ownDialog = activeDialogs.stream()
                    .filter(dialog -> dialog.userId() == userId)
                    .findFirst().orElse(null);

            // Чужая активная карточка принадлежит только автору черновика.
            if (activeMessageOwner != null && activeMessageOwner.userId() != userId) {
                answerCallback(callback.getId(), "Сейчас ботом пользуется другой участник. Попробуйте чуть позже.");
                return;
            }
            // Автор черновика тоже работает только с его последним сообщением.
            if (ownDialog != null && !Objects.equals(ownDialog.session().getMessageId(), messageId)) {
                if (isDraftOnlyAction(data.getAction())) deleteMessage(chatId, messageId);
                answerCallback(callback.getId(), "Эта кнопка уже устарела. Откройте последнее сообщение от бота.");
                return;
            }
            // Кнопки старого черновика без активной сессии больше ничего не запускают.
            if (ownDialog == null && isDraftOnlyAction(data.getAction())) {
                deleteMessage(chatId, messageId);
                answerCallback(callback.getId(), "Это сообщение больше неактуально.");
                return;
            }
        }
        if (group) sessions.clearNavigationMessage(chatId, messageId);
        answerCallback(callback.getId(), null);
        User user = spaceService.getOrCreateUser(userId, callback.getFrom().getUserName());
        Chat chat = group ? spaceService.getOrCreateChat(chatId, message.getChat().getTitle()) : null;
        if (group && isCompletionAction(data.getAction())) {
            Integer delivered = edit(chatId, messageId, mainMenuText(), menuKeyboard(true, userId));
            rememberNavigationMessage(chatId, userId, true, delivered != null ? delivered : messageId);
            return;
        }
        Integer replacementMessageId = null;
        try {
            switch (data.getAction()) {
                case TODAY, TOMORROW, WEEK, DOM, OPEN_SUBJECT, OPEN_COMPLETED_SUBJECT, ALL_COMPLETED -> { }
                default -> {
                    clearNumberedList(chatId, userId);
                    clearNumberedListsForMessage(chatId, messageId);
                }
            }

            switch (data.getAction()) {
                case MENU -> {
                    Integer promptMessageId = session.getPromptMessageId();
                    session.reset();
                    forgetCardView(chatId, messageId);
                    if (group) deleteMessage(chatId, promptMessageId);
                    edit(chatId, messageId, mainMenuText(), menuKeyboard(group, userId));
                }
                case ADD -> {
                    if (group && !isGroupAdmin(chatId, userId)) { send(chatId, "Добавлять задания могут только администраторы."); return; }
                    session.reset();
                    session.setState(DialogState.ADD_WAIT_HOMEWORK_TEXT);
                    startDescriptionPrompt(chatId, session, group, messageId);
                }
                case SAVE_PENDING -> {
                    if (session.getState() != DialogState.ADD_WAIT_CONFIRM) {
                        edit(chatId, messageId, "Этот черновик уже устарел. Начните добавление заново командой /add.", backKeyboard());
                        return;
                    }
                    if (group && !isGroupAdmin(chatId, userId)) {
                        session.reset();
                        send(chatId, "Добавлять задания могут только администраторы.");
                        return;
                    }
                    Subject subject = group ? subjectService.findOrCreateGroup(chat, session.getSubjectName())
                            : subjectService.findOrCreatePersonal(user, session.getSubjectName());
                    boolean notifications = group ? chat.isNotificationsEnabled() : user.isNotificationsEnabled();
                    LocalTime notificationTime = group ? chat.getNotificationTime() : user.getNotificationTime();
                    List<Integer> reminderDays = group
                            ? NotificationService.selectedReminderDays(chat.getReminderDaysMask(), chat.getReminderDaysBefore())
                            : NotificationService.selectedReminderDays(user.getReminderDaysMask(), user.getReminderDaysBefore());
                    try {
                        homeworkService.create(subject, user, session.getDescription(),
                                session.getDueDate(), session.getDueTime(), ZoneId.of(group ? chat.getTimezone() : user.getTimezone()),
                                notifications, notificationTime, reminderDays);
                    } catch (IllegalArgumentException duplicate) {
                        Integer promptMessageId = session.getPromptMessageId();
                        session.reset();
                        if (group) deleteMessage(chatId, promptMessageId);
                        edit(chatId, messageId, escapeHtml(duplicate.getMessage()), backKeyboard());
                        return;
                    }
                    Integer promptMessageId = session.getPromptMessageId();
                    session.reset();
                    if (group) deleteMessage(chatId, promptMessageId);
                    GroupMove saveMove = new GroupMove();
                    groupMove.set(saveMove);
                    try {
                        replacementMessageId = edit(chatId, messageId,
                                heading("✅ Задание сохранено!") + "\n\n" + mainMenuText(),
                                menuKeyboard(group, userId));
                    } finally {
                        groupMove.remove();
                    }
                }
                case EDIT_PENDING -> {
                    if (session.getState() != DialogState.ADD_WAIT_CONFIRM) {
                        edit(chatId, messageId, "Этот черновик уже устарел. Начните добавление заново командой /add.", backKeyboard());
                        return;
                    }
                    session.setState(DialogState.ADD_WAIT_DESCRIPTION);
                    session.setMessageId(messageId);
                    String prompt = "Отправьте новое описание задания одним сообщением.";
                    String text = heading("Изменение задания") + "\n"
                            + "<b>Предмет:</b> " + escapeHtml(session.getSubjectName()) + "\n"
                            + "<b>Текущее задание:</b>\n" + quoteTaskDescription(escapeHtml(session.getDescription())) + "\n"
                            + "<b>Сдать до:</b> " + escapeHtml(dueLabel(session.getDueDate(), session.getDueTime()))
                            + "\n\n" + prompt;
                    session.setPromptMessageId(null);
                    Integer delivered = edit(chatId, messageId, text, backKeyboard());
                    if (delivered != null) session.setMessageId(delivered);
                }
                case EDIT_PENDING_DEADLINE -> {
                    if (session.getState() != DialogState.ADD_WAIT_CONFIRM) {
                        edit(chatId, messageId, "Этот черновик уже устарел. Начните добавление заново командой /add.", backKeyboard());
                        return;
                    }
                    session.setState(DialogState.EDIT_WAIT_DEADLINE);
                    session.setMessageId(messageId);
                    String prompt = heading("📅 Изменение срока") + "\n\n"
                            + "Текущий срок: <b>" + escapeHtml(dueLabel(session.getDueDate(), session.getDueTime()))
                            + "</b>.\n\n"
                            + "Отправьте новый срок одним сообщением. Например: завтра 18:00, послезавтра, 26-12, пятница или 25.12.2026 09:30. "
                            + "Если срок не нужен, нажмите «Пропустить».";
                    Integer delivered = edit(chatId, messageId, prompt, deadlineKeyboard());
                    if (delivered != null) session.setMessageId(delivered);
                }
                case EDIT_PENDING_SUBJECT -> {
                    if (session.getState() != DialogState.ADD_WAIT_CONFIRM) {
                        edit(chatId, messageId, "Этот черновик уже устарел. Начните добавление заново командой /add.", backKeyboard());
                        return;
                    }
                    List<Subject> subjects = group
                            ? subjectService.getGroupSubjects(chat) : subjectService.getPersonalSubjects(user);
                    long page = subjectPageFor(subjects, session.getSubjectId());
                    session.setState(DialogState.EDIT_WAIT_SUBJECT);
                    session.setMessageId(messageId);
                    showSubjectPicker(chatId, user, chat, messageId, page, true);
                }
                case CANCEL_PENDING -> {
                    Integer promptMessageId = session.getPromptMessageId();
                    session.reset();
                    if (group) deleteMessage(chatId, promptMessageId);
                    edit(chatId, messageId, mainMenuText(), menuKeyboard(group, userId));
                }
                case TODAY -> showTasks(chatId, user, chat, LocalDate.now(zone(user, chat)), "Задания на сегодня", messageId, HomeworkListView.TODAY);
                case TOMORROW -> showTasks(chatId, user, chat, LocalDate.now(zone(user, chat)).plusDays(1), "Задания на завтра", messageId, HomeworkListView.TOMORROW);
                case WEEK -> showWeek(chatId, user, chat, messageId);
                case DOM -> showAll(chatId, user, chat, messageId);
                case COMPLETED -> {
                    session.reset();
                    showAllCompleted(chatId, user, chat, messageId);
                }
                case SUBJECTS -> {
                    session.reset();
                    showSubjects(chatId, user, chat, messageId);
                }
                case SETTINGS -> {
                    Integer promptMessageId = session.getPromptMessageId();
                    session.reset();
                    if (group) deleteMessage(chatId, promptMessageId);
                    showSettings(chatId, user, chat, messageId);
                }
                case ALL_COMPLETED -> showAllCompleted(chatId, user, chat, messageId);
                case SELECT_SUBJECT -> {
                    if (group && !isGroupAdmin(chatId, userId)) {
                        send(chatId, "Добавлять задания могут только администраторы.");
                        return;
                    }
                    selectSubjectForAdd(chatId, messageId, user, chat, data.longPayload());
                }
                case OPEN_SUBJECT -> {
                    if (group) showGroupSubjectsList(chatId, chat, messageId, null);
                    else showSubject(chatId, user, chat, data.longPayload(), messageId);
                }
                case OPEN_COMPLETED_SUBJECT -> showCompletedSubject(chatId, user, chat, data.longPayload(), messageId);
                case SUBJECTS_PAGE -> showSubjectPicker(chatId, user, chat, messageId, data.longPayload(), true);
                case SUBJECTS_LIST_PAGE -> {
                    if (group) showGroupSubjectsList(chatId, chat, messageId, null);
                    else showSubjectPicker(chatId, user, chat, messageId, data.longPayload(), false);
                }
                case COMPLETED_SUBJECTS_PAGE -> showCompletedSubjects(chatId, user, chat, messageId, data.longPayload());
                case TOGGLE_DONE -> toggleDone(chatId, messageId, user, chat, data.longPayload());
                case RENAME_SUBJECT, DELETE_SUBJECT ->
                        edit(chatId, messageId, "Дополнительные действия с предметами появятся позже.", backKeyboard());
                case ADD_SUBJECT -> {
                    if (group && !isGroupAdmin(chatId, userId)) { send(chatId, "Добавлять предметы в группе могут только администраторы."); return; }
                    boolean editing = session.getState() == DialogState.EDIT_WAIT_SUBJECT;
                    if ((!editing && session.getState() != DialogState.ADD_WAIT_SUBJECT)
                            || session.getDescription() == null) {
                        session.reset();
                        edit(chatId, messageId, "Этот выбор уже устарел. Начните добавление задания заново.", backKeyboard());
                        return;
                    }
                    session.setState(editing ? DialogState.EDIT_WAIT_SUBJECT_NAME
                            : DialogState.ADD_WAIT_SUBJECT_NAME);
                    String prompt = "Введите название предмета одним сообщением.";
                    InlineKeyboardMarkup keyboard = group || editing
                            ? backKeyboard() : backToSubjectsKeyboard(CallbackAction.ADD);
                    Integer delivered = edit(chatId, messageId, prompt, keyboard);
                    if (delivered != null) session.setMessageId(delivered);
                }
                case ADD_SUBJECT_ONLY -> {
                    if (group && !isGroupAdmin(chatId, userId)) { send(chatId, "Добавлять предметы в группе могут только администраторы."); return; }
                    session.reset();
                    session.setState(DialogState.SUBJECT_ADD_WAIT_NAME);
                    session.setMessageId(messageId);
                    String prompt = "Введите название предмета одним сообщением. После этого вернёмся к списку.";
                    Integer delivered = edit(chatId, messageId, prompt,
                            backToSubjectsKeyboard(CallbackAction.SUBJECTS));
                    if (delivered != null) session.setMessageId(delivered);
                }
                case NO_DUE -> {
                    if (session.getState() != DialogState.ADD_WAIT_DEADLINE
                            && session.getState() != DialogState.EDIT_WAIT_DEADLINE) {
                        edit(chatId, messageId, "Этот черновик уже устарел. Начните добавление заново командой /add.", backKeyboard());
                        return;
                    }
                    session.setDueDate(null);
                    session.setDueTime(null);
                    session.setState(DialogState.ADD_WAIT_CONFIRM);
                    session.setMessageId(messageId);
                    Integer delivered = edit(chatId, messageId, addConfirmationText(session),
                            addConfirmationKeyboard());
                    if (delivered != null) session.setMessageId(delivered);
                }
                case TOGGLE_NOTIFICATIONS -> {
                    session.reset();
                    toggleNotifications(chatId, messageId, userId, user, chat);
                }
                case EDIT_TIMEZONE -> {
                    session.reset();
                    if (!ensureCanChangeSettings(chatId, messageId, userId, chat)) return;
                    showTimeZonePicker(chatId, messageId, chat == null ? user.getTimezone() : chat.getTimezone());
                }
                case SET_TIMEZONE -> {
                    session.reset();
                    setTimeZone(chatId, messageId, userId, user, chat, data.getPayload());
                }
                case EDIT_NOTIFICATION_TIME -> {
                    if (!ensureCanChangeSettings(chatId, messageId, userId, chat)) return;
                    startNotificationTimeEdit(session, user, chat, group, chatId, messageId);
                }
                case MULTIPLE_REMINDERS -> {
                    session.reset();
                    if (!ensureCanChangeSettings(chatId, messageId, userId, chat)) return;
                    showReminderDaysPicker(chatId, messageId, user, chat);
                }
                case SET_REMINDER_DAYS -> {
                    session.reset();
                    toggleReminderDay(chatId, messageId, userId, user, chat, (int) data.longPayload());
                }
                case ALL_REMINDER_DAYS -> {
                    session.reset();
                    toggleAllReminderDays(chatId, messageId, userId, user, chat);
                }
                case ADMIN_PANEL -> {
                    if (group || !isAdmin(userId)) return;
                    session.reset();
                    showAdminPanel(chatId, messageId, null);
                }
                case ADMIN_BROADCAST -> {
                    if (group || !isAdmin(userId)) return;
                    session.reset();
                    session.setState(DialogState.ADMIN_WAIT_BROADCAST_TEXT);
                    session.setMessageId(messageId);
                    edit(chatId, messageId,
                            heading("📢 Рассылка") + "\n\nОтправьте текст рассылки одним сообщением. Его получат все пользователи и группы.",
                            adminBackKeyboard());
                }
                case ADMIN_DISABLE_NOTIFICATIONS -> {
                    if (group || !isAdmin(userId)) return;
                    session.reset();
                    if (adminService.areNotificationsMutedByAdmin()) {
                        adminService.unmuteNotificationsForEveryone();
                        showAdminPanel(chatId, messageId,
                                "🔔 Уведомления снова включены. Для каждого восстановлены прежние настройки.");
                    } else {
                        adminService.muteNotificationsForEveryone(adminChatId);
                        showAdminPanel(chatId, messageId,
                                "🔕 Уведомления временно отключены для всех. При повторном включении прежние настройки восстановятся.");
                    }
                }
                case ADMIN_SEND_ALL_HOMEWORKS -> {
                    if (group || !isAdmin(userId)) return;
                    session.reset();
                    SendAllResult result = sendAllHomeworksToEveryone(user);
                    showAdminPanel(chatId, messageId,
                            "Задания отправлены всем. Пользователей: " + result.users()
                                    + ", групп: " + result.chats() + ", ошибок: " + result.errors() + ".");
                }
                case SET_DUE_TODAY, SET_DUE_TOMORROW ->
                        edit(chatId, messageId, "Эта настройка пока недоступна.", backKeyboard());
            }
        } finally {
            if (session.getState() == DialogState.IDLE) {
                rememberNavigationMessage(chatId, userId, true,
                        replacementMessageId != null ? replacementMessageId : messageId);
            }
            groupMove.remove();
        }
    }

    private void showNavigationMessage(long chatId, long userId, boolean group, Integer editMessageId,
                                       String text, InlineKeyboardMarkup keyboard) throws Exception {
        Integer delivered;
        if (editMessageId != null) {
            delivered = edit(chatId, editMessageId, text, keyboard);
        } else {
            Message sent = send(chatId, text, keyboard);
            delivered = sent == null ? null : sent.getMessageId();
        }
        if (delivered != null) {
            rememberNavigationMessage(chatId, userId, true, delivered);
        }
    }

    private void rememberNavigationMessage(long chatId, long userId, boolean group, Integer messageId) {
        if (messageId == null) return;
        sessions.get(chatId, userId).setNavigationMessageId(messageId);
    }

    private String mainMenuText() {
        return heading("🗂 Главное меню")
                + "\n\n<b>Быстрое добавление задания:</b>\n"
                + "\n/add [предмет]\n[описание]\n[дата] [время] (время необязательно)\n\n"
                + "Выберите, что хотите сделать:";
    }

    private InlineKeyboardMarkup menuKeyboard(boolean group, long userId) {
        List<InlineKeyboardRow> rows = new ArrayList<>();
        rows.add(new InlineKeyboardRow(button("Добавить задание", CallbackAction.ADD)));
        rows.add(new InlineKeyboardRow(
                button("Сегодня", CallbackAction.TODAY),
                button("Завтра", CallbackAction.TOMORROW),
                button("Неделя", CallbackAction.WEEK)));
        if (group) {
            rows.add(new InlineKeyboardRow(button("Все задания", CallbackAction.DOM)));
        } else {
            rows.add(new InlineKeyboardRow(
                    button("Все задания", CallbackAction.DOM),
                    button("Выполненные", CallbackAction.COMPLETED)));
        }
        rows.add(new InlineKeyboardRow(
                button("Предметы", CallbackAction.SUBJECTS),
                button("Настройки", CallbackAction.SETTINGS)));
        if (!group && isAdmin(userId)) {
            rows.add(new InlineKeyboardRow(button("🛠 Панель администратора", CallbackAction.ADMIN_PANEL)));
        }
        return new InlineKeyboardMarkup(rows);
    }

    private InlineKeyboardButton menuButton() {
        return button("В меню", CallbackAction.MENU);
    }

    private InlineKeyboardMarkup backKeyboard() {
        return keyboard(List.of(menuButton()));
    }

    private InlineKeyboardMarkup backToSubjectsKeyboard(CallbackAction action) {
        return new InlineKeyboardMarkup(List.of(
                new InlineKeyboardRow(button("← К предметам", action), menuButton())));
    }

    private void sendMenuFooter(long chatId) throws Exception {
        send(chatId, heading("Вернуться в меню:"), backKeyboard());
    }

    private Integer showTasks(long chatId, User user, Chat chat, LocalDate date, String title,
                              Integer editMessageId, HomeworkListView view) throws Exception {
        List<Homework> tasks = chat == null ? homeworkService.personalByDate(user, date) : homeworkService.groupByDate(chat, date);
        String header = heading("📌 " + title);
        if (tasks.isEmpty()) {
            clearNumberedList(chatId, user.getTelegramId());
            return deliverListMessage(chatId, editMessageId, header + "\nПока заданий нет. ✨");
        }
        StringBuilder text = new StringBuilder(header);
        List<Long> homeworkIds = new ArrayList<>();
        appendSubjectGroupedTasks(text, 1, tasks, user, chat, false, homeworkIds);
        if (chat == null) appendCompletionHint(text);
        Integer deliveredMessageId = deliverListMessage(chatId, editMessageId, text.toString());
        if (chat == null) {
            rememberNumberedList(chatId, user.getTelegramId(), view, date, null, deliveredMessageId, homeworkIds);
        } else {
            clearNumberedList(chatId, user.getTelegramId());
            clearNumberedListsForMessage(chatId, deliveredMessageId);
        }
        return deliveredMessageId;
    }

    private Integer showWeek(long chatId, User user, Chat chat, Integer editMessageId) throws Exception {
        return showWeek(chatId, user, chat, editMessageId, LocalDate.now(zone(user, chat)));
    }

    private Integer showWeek(long chatId, User user, Chat chat, Integer editMessageId, LocalDate today) throws Exception {
        List<List<Homework>> days = new ArrayList<>();
        boolean any = false;
        for (int i = 0; i < 7; i++) {
            LocalDate date = today.plusDays(i);
            List<Homework> tasks = chat == null ? homeworkService.personalByDate(user, date) : homeworkService.groupByDate(chat, date);
            days.add(tasks);
            any |= !tasks.isEmpty();
        }
        String header = heading("🗓 Задания на ближайшие 7 дней");
        if (!any) {
            clearNumberedList(chatId, user.getTelegramId());
            return deliverListMessage(chatId, editMessageId, header + "\nПока заданий нет. ✨");
        }
        StringBuilder text = new StringBuilder(header);
        List<Long> homeworkIds = new ArrayList<>();
        int number = 1;
        for (int i = 0; i < days.size(); i++) {
            if (!days.get(i).isEmpty()) {
                text.append("\n\n").append(heading("📅 " + today.plusDays(i).format(DATE_FORMAT) + ":"));
                number = appendSubjectGroupedTasks(text, number, days.get(i), user, chat, false, homeworkIds);
            }
        }
        if (chat == null) appendCompletionHint(text);
        Integer deliveredMessageId = deliverListMessage(chatId, editMessageId, text.toString());
        if (chat == null) {
            rememberNumberedList(chatId, user.getTelegramId(), HomeworkListView.WEEK, today, null,
                    deliveredMessageId, homeworkIds);
        } else {
            clearNumberedList(chatId, user.getTelegramId());
            clearNumberedListsForMessage(chatId, deliveredMessageId);
        }
        return deliveredMessageId;
    }

    private Integer showAll(long chatId, User user, Chat chat, Integer editMessageId) throws Exception {
        List<Homework> tasks = chat == null ? homeworkService.personalAll(user) : homeworkService.groupAll(chat);
        LocalDate today = LocalDate.now(zone(user, chat));
        List<Homework> overdue = tasks.stream().filter(h -> h.getDueDate() != null && h.getDueDate().isBefore(today)).toList();
        List<Homework> active = tasks.stream().filter(h -> h.getDueDate() != null && !h.getDueDate().isBefore(today)).toList();
        List<Homework> noDue = tasks.stream().filter(h -> h.getDueDate() == null).toList();
        String header = heading("📚 Все задания");
        if (tasks.isEmpty()) {
            clearNumberedList(chatId, user.getTelegramId());
            return deliverListMessage(chatId, editMessageId, header + "\nПока заданий нет. ✨", true);
        }
        StringBuilder text = new StringBuilder(header);
        List<Long> homeworkIds = new ArrayList<>();
        int number = 1;
        if (!active.isEmpty()) {
            text.append("\n\n").append(heading("📌 Актуальные:"));
            number = appendSubjectGroupedTasks(text, number, active, user, chat, true, homeworkIds);
        }
        if (!overdue.isEmpty()) {
            text.append("\n\n").append(heading("⏳ Срок прошёл:"));
            number = appendSubjectGroupedTasks(text, number, overdue, user, chat, true, homeworkIds);
        }
        if (!noDue.isEmpty()) {
            text.append("\n\n").append(heading("📝 Без срока:"));
            number = appendSubjectGroupedTasks(text, number, noDue, user, chat, true, homeworkIds);
        }
        if (chat == null) appendCompletionHint(text);
        Integer deliveredMessageId = deliverListMessage(chatId, editMessageId, text.toString(), true);
        if (chat == null) {
            rememberNumberedList(chatId, user.getTelegramId(), HomeworkListView.ALL, null, null,
                    deliveredMessageId, homeworkIds);
        } else {
            clearNumberedList(chatId, user.getTelegramId());
            clearNumberedListsForMessage(chatId, deliveredMessageId);
        }
        return deliveredMessageId;
    }

    private Integer showSubjectPicker(long chatId, User user, Chat chat, Integer editMessageId,
                                      long requestedPage, boolean adding) throws Exception {
        return showSubjectPicker(chatId, user, chat, editMessageId, requestedPage, adding, null);
    }

    private Integer showSubjectPicker(long chatId, User user, Chat chat, Integer editMessageId,
                                      long requestedPage, boolean adding, String notice) throws Exception {
        List<Subject> subjects = chat == null ? subjectService.getPersonalSubjects(user) : subjectService.getGroupSubjects(chat);
        int pages = subjectPageCount(subjects.size());
        int page = (int) Math.max(1, Math.min(requestedPage, pages));
        String text = subjectPickerText(subjects.size(), pages, page);
        if (notice != null && !notice.isBlank()) {
            text = escapeHtml(notice) + "\n\n" + text;
        }
        InlineKeyboardMarkup markup = subjectPickerKeyboard(subjects, page, pages, adding);
        Integer delivered;
        if (editMessageId != null) {
            delivered = edit(chatId, editMessageId, text, markup);
        } else {
            Message sent = send(chatId, text, markup);
            delivered = sent == null ? null : sent.getMessageId();
        }
        if (adding && delivered != null) {
            DialogSession session = sessions.get(chatId, user.getTelegramId());
            if (session.getState() == DialogState.ADD_WAIT_SUBJECT
                    || session.getState() == DialogState.EDIT_WAIT_SUBJECT) {
                session.setMessageId(delivered);
            }
        }
        return delivered;
    }

    private int subjectPageCount(int total) {
        if (total <= SUBJECTS_FIRST_PAGE) return 1;
        int remaining = total - SUBJECTS_FIRST_PAGE;
        return 1 + (remaining + SUBJECTS_NEXT_PAGE - 1) / SUBJECTS_NEXT_PAGE;
    }

    private long subjectPageFor(List<Subject> subjects, Long subjectId) {
        for (int i = 0; i < subjects.size(); i++) {
            if (subjects.get(i).getId().equals(subjectId)) {
                if (i < SUBJECTS_FIRST_PAGE) return 1;
                return 2L + (i - SUBJECTS_FIRST_PAGE) / SUBJECTS_NEXT_PAGE;
            }
        }
        return 1;
    }

    private String subjectPickerText(int total, int pages, int page) {
        if (total == 0) return heading("📚 Предметы") + "\nПока здесь пусто. Добавьте первый предмет, чтобы записывать задания.";
        String text = heading("📚 Предметы") + "\nВыберите предмет или добавьте новый.";
        if (pages > 1) text += "\nСтраница " + page + " из " + pages + ".";
        return text;
    }

    private InlineKeyboardMarkup subjectPickerKeyboard(List<Subject> subjects, int page, int pages, boolean adding) {
        List<InlineKeyboardRow> rows = new ArrayList<>();
        CallbackAction addAction = adding ? CallbackAction.ADD_SUBJECT : CallbackAction.ADD_SUBJECT_ONLY;
        CallbackAction pageAction = adding ? CallbackAction.SUBJECTS_PAGE : CallbackAction.SUBJECTS_LIST_PAGE;
        if (pages == 1) {
            rows.add(new InlineKeyboardRow(button("Добавить предмет", addAction)));
            addSubjectRows(rows, subjects, adding);
            rows.add(new InlineKeyboardRow(menuButton()));
            return new InlineKeyboardMarkup(rows);
        }

        // На страницах с пагинацией добавление предмета сверху, а нижний ряд — навигация.
        rows.add(new InlineKeyboardRow(button("Добавить предмет", addAction)));
        if (page == 1) {
            addSubjectRows(rows, subjects.subList(0, 6), adding);
            InlineKeyboardRow last = new InlineKeyboardRow();
            last.add(subjectButton(subjects.get(6), adding));
            last.add(menuButton());
            last.add(button("Следующая →", pageAction, page + 1L));
            rows.add(last);
        } else {
            int from = SUBJECTS_FIRST_PAGE + (page - 2) * SUBJECTS_NEXT_PAGE;
            int to = Math.min(subjects.size(), from + SUBJECTS_NEXT_PAGE);
            addSubjectRows(rows, subjects.subList(from, to), adding);
            InlineKeyboardRow nav = new InlineKeyboardRow();
            nav.add(button("← Назад", pageAction, page - 1L));
            nav.add(menuButton());
            if (page < pages) nav.add(button("Следующая →", pageAction, page + 1L));
            rows.add(nav);
        }
        return new InlineKeyboardMarkup(rows);
    }

    private void addSubjectRows(List<InlineKeyboardRow> rows, List<Subject> subjects, boolean adding) {
        addSubjectRows(rows, subjects, adding ? CallbackAction.SELECT_SUBJECT : CallbackAction.OPEN_SUBJECT);
    }

    private void addSubjectRows(List<InlineKeyboardRow> rows, List<Subject> subjects, CallbackAction action) {
        for (int i = 0; i < subjects.size(); i += SUBJECT_COLUMNS) {
            InlineKeyboardRow row = new InlineKeyboardRow();
            int end = Math.min(i + SUBJECT_COLUMNS, subjects.size());
            for (int j = i; j < end; j++) row.add(subjectButton(subjects.get(j), action));
            rows.add(row);
        }
    }

    private InlineKeyboardButton subjectButton(Subject subject, boolean adding) {
        return subjectButton(subject, adding ? CallbackAction.SELECT_SUBJECT : CallbackAction.OPEN_SUBJECT);
    }

    private InlineKeyboardButton subjectButton(Subject subject, CallbackAction action) {
        return button(subject.getName(), action, subject.getId());
    }

    private void selectSubjectForAdd(long chatId, Integer messageId, User user, Chat chat, long subjectId) throws Exception {
        List<Subject> subjects = chat == null ? subjectService.getPersonalSubjects(user) : subjectService.getGroupSubjects(chat);
        Subject subject = subjects.stream().filter(s -> s.getId() == subjectId).findFirst().orElse(null);
        if (subject == null) {
            showSubjectPicker(chatId, user, chat, messageId, 1, true);
            return;
        }

        DialogSession session = sessions.get(chatId, user.getTelegramId());
        boolean editing = session.getState() == DialogState.EDIT_WAIT_SUBJECT;
        if ((!editing && session.getState() != DialogState.ADD_WAIT_SUBJECT)
                || session.getDescription() == null) {
            session.reset();
            edit(chatId, messageId, "Этот выбор уже устарел. Начните добавление задания заново.", backKeyboard());
            return;
        }
        session.setSubjectId(subject.getId());
        session.setSubjectName(subject.getName());
        if (editing) {
            session.setState(DialogState.ADD_WAIT_CONFIRM);
            Integer delivered = edit(chatId, messageId, addConfirmationText(session),
                    addConfirmationKeyboard());
            if (delivered != null) session.setMessageId(delivered);
        } else {
            session.setState(DialogState.ADD_WAIT_DEADLINE);
            requestDeadline(chatId, session, chat != null, messageId, null);
        }
    }

    private Integer showSubjects(long chatId, User user, Chat chat, Integer editMessageId) throws Exception {
        if (chat != null) {
            return showGroupSubjectsList(chatId, chat, editMessageId, null);
        } else {
            return showSubjectPicker(chatId, user, chat, editMessageId, 1, false);
        }
    }

    private Integer showGroupSubjectsList(long chatId, Chat chat, Integer editMessageId, String notice) throws Exception {
        List<Subject> subjects = subjectService.getGroupSubjects(chat);
        StringBuilder text = new StringBuilder(heading("📚 Предметы"));
        if (notice != null && !notice.isBlank()) {
            text.append("\n\n").append(escapeHtml(notice));
        }
        if (subjects.isEmpty()) {
            text.append("\n\nПока предметов нет. Администратор может добавить первый.");
        } else {
            text.append("\n\n");
            for (int i = 0; i < subjects.size(); i++) {
                if (i > 0) text.append("\n");
                text.append(i + 1).append(". ").append(escapeHtml(subjects.get(i).getName()));
            }
        }
        InlineKeyboardMarkup markup = new InlineKeyboardMarkup(List.of(new InlineKeyboardRow(
                button("Добавить предмет", CallbackAction.ADD_SUBJECT_ONLY), menuButton())));
        if (editMessageId != null) return edit(chatId, editMessageId, text.toString(), markup);
        Message sent = send(chatId, text.toString(), markup);
        return sent == null ? null : sent.getMessageId();
    }

    private void showSubject(long chatId, User user, Chat chat, long subjectId, Integer editMessageId) throws Exception {
        if (chat != null) {
            showGroupSubjectsList(chatId, chat, editMessageId, null);
            return;
        }
        List<Subject> subjects = chat == null ? subjectService.getPersonalSubjects(user) : subjectService.getGroupSubjects(chat);
        Subject subject = subjects.stream().filter(s -> s.getId() == subjectId).findFirst().orElse(null);
        if (subject == null) {
            if (editMessageId != null) edit(chatId, editMessageId, "Не удалось найти этот предмет.", backKeyboard());
            else send(chatId, "Не удалось найти этот предмет.", backKeyboard());
            return;
        }
        List<Homework> tasks = homeworkService.findAllBySubject(subject);
        showSubjectHomework(chatId, editMessageId, subject.getId(), subject.getName(), tasks, user, chat);
    }

    private void showSubjectHomework(long chatId, Integer editMessageId, long subjectId, String subjectName,
                                     List<Homework> tasks, User user, Chat chat) throws Exception {
        String header = heading("📚 Предмет: " + subjectName);
        if (tasks.isEmpty()) {
            clearNumberedList(chatId, user.getTelegramId());
            deliverListMessage(chatId, editMessageId, header + "\nПока заданий нет. ✨");
            return;
        }

        List<Homework> sorted = new ArrayList<>(tasks);
        sorted.sort(Comparator.comparing(Homework::getDueDate,
                        Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(Homework::getDueTime, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(Homework::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder())));
        Map<LocalDate, List<Homework>> byDate = new TreeMap<>(Comparator.nullsLast(Comparator.naturalOrder()));
        for (Homework task : sorted) {
            byDate.computeIfAbsent(task.getDueDate(), ignored -> new ArrayList<>()).add(task);
        }

        StringBuilder text = new StringBuilder(header);
        List<Long> homeworkIds = new ArrayList<>();
        int number = 1;
        for (Map.Entry<LocalDate, List<Homework>> group : byDate.entrySet()) {
            text.append("\n\n").append(group.getKey() == null
                    ? heading("📅 Без срока:")
                    : heading("📅 " + group.getKey().format(DATE_FORMAT) + ":"));
            for (Homework task : group.getValue()) {
                appendNumberedTask(text, number++, task, user, chat, false, false, chat == null);
                homeworkIds.add(task.getId());
            }
        }
        if (chat == null) appendCompletionHint(text);
        Integer deliveredMessageId = deliverListMessage(chatId, editMessageId, text.toString());
        if (chat == null) {
            rememberNumberedList(chatId, user.getTelegramId(), HomeworkListView.SUBJECT, null, subjectId,
                    deliveredMessageId, homeworkIds);
        } else {
            clearNumberedList(chatId, user.getTelegramId());
            clearNumberedListsForMessage(chatId, deliveredMessageId);
        }
    }

    private void showCompletedSubjects(long chatId, User user, Chat chat, Integer editMessageId, long requestedPage) throws Exception {
        List<Subject> subjects = chat == null ? subjectService.getPersonalSubjects(user) : subjectService.getGroupSubjects(chat);
        int pages = completedSubjectPageCount(subjects.size());
        int page = (int) Math.max(1, Math.min(requestedPage, pages));
        String text = heading("✅ Выполненные задания")
                + (subjects.isEmpty() ? "\nПока предметов нет." : "\nВыберите предмет:");
        if (pages > 1) text += "\nСтраница " + page + " из " + pages + ".";
        InlineKeyboardMarkup markup = completedSubjectsKeyboard(subjects, page, pages);
        if (editMessageId != null) edit(chatId, editMessageId, text, markup);
        else send(chatId, text, markup);
    }

    private int completedSubjectPageCount(int total) {
        return Math.max(1, (total + COMPLETED_SUBJECTS_PAGE_SIZE - 1) / COMPLETED_SUBJECTS_PAGE_SIZE);
    }

    private InlineKeyboardMarkup completedSubjectsKeyboard(List<Subject> subjects, int page, int pages) {
        List<InlineKeyboardRow> rows = new ArrayList<>();
        int from = (page - 1) * COMPLETED_SUBJECTS_PAGE_SIZE;
        int to = Math.min(subjects.size(), from + COMPLETED_SUBJECTS_PAGE_SIZE);
        addSubjectRows(rows, subjects.subList(from, to), CallbackAction.OPEN_COMPLETED_SUBJECT);

        InlineKeyboardRow controls = new InlineKeyboardRow();
        if (page > 1) controls.add(button("← Назад", CallbackAction.COMPLETED_SUBJECTS_PAGE, page - 1L));
        controls.add(button("Все выполненные", CallbackAction.ALL_COMPLETED));
        controls.add(menuButton());
        if (page < pages) controls.add(button("Следующая →", CallbackAction.COMPLETED_SUBJECTS_PAGE, page + 1L));
        rows.add(controls);
        return new InlineKeyboardMarkup(rows);
    }

    private List<HomeworkCompletion> completedInSpace(User user, Chat chat) {
        return chat == null ? homeworkService.personalCompleted(user) : homeworkService.groupCompleted(chat, user);
    }

    private String completedHomeworkMeta(HomeworkCompletion completion, ZoneId zone) {
        StringBuilder text = new StringBuilder();
        if (completion.getCompletedAt() == null) {
            text.append("✅ <b>Выполнено:</b> дата не указана");
        } else {
            var completedAt = completion.getCompletedAt().atZone(zone);
            text.append("✅ <b>Выполнено:</b> ")
                    .append(completedAt.format(DATE_FORMAT))
                    .append(" ")
                    .append(completedAt.format(TIME_FORMAT));
        }
        return text.toString();
    }

    private void showCompletedSubject(long chatId, User user, Chat chat, long subjectId, Integer editMessageId) throws Exception {
        List<Subject> subjects = chat == null ? subjectService.getPersonalSubjects(user) : subjectService.getGroupSubjects(chat);
        Subject subject = subjects.stream().filter(s -> s.getId() == subjectId).findFirst().orElse(null);
        if (subject == null) {
            if (editMessageId != null) edit(chatId, editMessageId, "Не удалось найти этот предмет.", backKeyboard());
            else send(chatId, "Не удалось найти этот предмет.", backKeyboard());
            return;
        }
        List<HomeworkCompletion> completed = completedInSpace(user, chat).stream()
                .filter(c -> c.getHomework().getSubject().getId().equals(subjectId))
                .toList();
        String header = heading("📚 Предмет: " + subject.getName());
        if (completed.isEmpty()) {
            clearNumberedList(chatId, user.getTelegramId());
            deliverListMessage(chatId, editMessageId, header + "\nВыполненных заданий пока нет.");
            return;
        }
        ZoneId zone = zone(user, chat);
        StringBuilder text = new StringBuilder(header);
        int number = 1;
        for (HomeworkCompletion completion : completed) {
            text.append("\n\n<b>").append(number++).append(".</b>\n")
                    .append(quoteTaskDescription(escapeHtml(completion.getHomework().getDescription())))
                    .append("\n").append(completedHomeworkMeta(completion, zone));
        }
        clearNumberedList(chatId, user.getTelegramId());
        deliverListMessage(chatId, editMessageId, text.toString());
    }

    private void showAllCompleted(long chatId, User user, Chat chat, Integer editMessageId) throws Exception {
        List<HomeworkCompletion> completed = completedInSpace(user, chat);
        String header = heading("✅ Все выполненные задания");
        if (completed.isEmpty()) {
            clearNumberedList(chatId, user.getTelegramId());
            deliverListMessage(chatId, editMessageId, header + "\nПока здесь пусто. Выполненные задания появятся здесь.");
            return;
        }

        Map<Long, List<HomeworkCompletion>> bySubject = new LinkedHashMap<>();
        for (HomeworkCompletion completion : completed) {
            Long id = completion.getHomework().getSubject().getId();
            bySubject.computeIfAbsent(id, ignored -> new ArrayList<>()).add(completion);
        }
        ZoneId zone = zone(user, chat);
        StringBuilder text = new StringBuilder(header);
        int number = 1;
        for (List<HomeworkCompletion> group : bySubject.values()) {
            text.append("\n\n").append(heading("📚 Предмет: " + group.get(0).getHomework().getSubject().getName()));
            for (HomeworkCompletion completion : group) {
                text.append("\n\n<b>").append(number++).append(".</b>\n")
                        .append(quoteTaskDescription(escapeHtml(completion.getHomework().getDescription())))
                        .append("\n").append(completedHomeworkMeta(completion, zone));
            }
        }
        clearNumberedList(chatId, user.getTelegramId());
        deliverListMessage(chatId, editMessageId, text.toString());
    }

    private Integer showSettings(long chatId, User user, Chat chat, Integer editMessageId) throws Exception {
        String zone = chat == null ? user.getTimezone() : chat.getTimezone();
        boolean enabled = chat == null ? user.isNotificationsEnabled() : chat.isNotificationsEnabled();
        LocalTime notificationTime = chat == null ? user.getNotificationTime() : chat.getNotificationTime();
        List<Integer> reminderDays = selectedReminderDays(user, chat);
        String text = heading("⚙️ Настройки") + "\n\n"
                + "🕒 <b>Часовой пояс:</b> " + mskLabel(zone) + "\n"
                + (enabled ? "🔔 <b>Уведомления:</b> включены\n" : "🔕 <b>Уведомления:</b> выключены\n")
                + "⏰ <b>Время напоминаний:</b> " + notificationTime.format(TIME_FORMAT) + "\n"
                + "🗓 <b>Напоминать заранее:</b> " + reminderDaysSummary(reminderDays)
                + "\n\n" + (enabled
                ? "Напоминания приходят в выбранное время. В день сдачи я напомню ещё раз. "
                + "Если выбранные дни уже прошли, отправлю напоминание в 07:00 или раньше, если срок наступит до этого времени."
                : "Включите уведомления, чтобы снова получать напоминания.");
        InlineKeyboardMarkup markup = settingsKeyboard(enabled);
        if (editMessageId != null) return edit(chatId, editMessageId, text, markup);
        Message sent = send(chatId, text, markup);
        return sent == null ? null : sent.getMessageId();
    }

    private boolean isAdmin(long userId) {
        return userId == adminChatId;
    }

    private void showAdminPanel(long chatId, Integer messageId, String notice) throws Exception {
        String text = heading("🛠 Панель администратора") + "\n\n"
                + "Пользователей: " + adminService.allUsers().size() + "\n"
                + "Групп: " + adminService.allChats().size();
        if (notice != null && !notice.isBlank()) {
            text += "\n\n" + escapeHtml(notice);
        }
        boolean mutedByAdmin = adminService.areNotificationsMutedByAdmin();
        InlineKeyboardMarkup markup = adminPanelKeyboard(mutedByAdmin);
        if (messageId != null) edit(chatId, messageId, text, markup);
        else send(chatId, text, markup);
    }

    private InlineKeyboardMarkup adminPanelKeyboard(boolean mutedByAdmin) {
        return new InlineKeyboardMarkup(List.of(
                new InlineKeyboardRow(button("📢 Рассылка", CallbackAction.ADMIN_BROADCAST)),
                new InlineKeyboardRow(button(mutedByAdmin ? "🔔 Включить уведомления всем"
                                : "🔕 Отключить уведомления всем",
                        CallbackAction.ADMIN_DISABLE_NOTIFICATIONS)),
                new InlineKeyboardRow(button("📚 Отправить всем задания",
                        CallbackAction.ADMIN_SEND_ALL_HOMEWORKS)),
                new InlineKeyboardRow(menuButton())));
    }

    private InlineKeyboardMarkup adminBackKeyboard() {
        return new InlineKeyboardMarkup(List.of(
                new InlineKeyboardRow(button("← В панель администратора", CallbackAction.ADMIN_PANEL))));
    }

    private void handleAdminBroadcast(Message message, DialogSession session, boolean group) throws Exception {
        long chatId = message.getChatId();
        long userId = message.getFrom().getId();
        Integer promptMessageId = session.getMessageId();
        session.reset();
        if (group || !isAdmin(userId)) return;

        String text = message.getText();
        if (text == null || text.isBlank()) return;
        String broadcast = "📢 Сообщение от администратора\n\n" + text;
        if (broadcast.length() > 4096) {
            String tooLong = "Текст слишком длинный. Максимальная длина рассылки - 4096 символов.";
            if (promptMessageId != null) edit(chatId, promptMessageId, tooLong, adminBackKeyboard());
            else send(chatId, tooLong, adminBackKeyboard());
            return;
        }

        int sent = 0;
        int errors = 0;
        for (Long recipientId : adminService.allRecipientChatIds()) {
            if (recipientId == adminChatId) continue;
            try {
                sendPlain(recipientId, broadcast);
                sent++;
            } catch (Exception exception) {
                errors++;
            }
        }
        String result = heading("📢 Рассылка") + "\n\nОтправлено: " + sent + "\nОшибок: " + errors;
        if (promptMessageId != null) edit(chatId, promptMessageId, result, adminBackKeyboard());
        else send(chatId, result, adminBackKeyboard());
    }

    private SendAllResult sendAllHomeworksToEveryone(User admin) {
        int usersSent = 0;
        int chatsSent = 0;
        int errors = 0;
        for (User recipient : adminService.allUsers()) {
            if (recipient.getTelegramId() == adminChatId) continue;
            try {
                showAll(recipient.getTelegramId(), recipient, null, null);
                usersSent++;
            } catch (Exception exception) {
                errors++;
            }
        }
        for (Chat group : adminService.allChats()) {
            try {
                showAll(group.getTelegramChatId(), admin, group, null);
                chatsSent++;
            } catch (Exception exception) {
                errors++;
            }
        }
        return new SendAllResult(usersSent, chatsSent, errors);
    }

    private void sendPlain(long chatId, String text) throws Exception {
        telegramClient.execute(SendMessage.builder()
                .chatId(Long.toString(chatId))
                .text(text)
                .build());
    }

    private List<Integer> selectedReminderDays(User user, Chat chat) {
        return chat == null
                ? NotificationService.selectedReminderDays(user.getReminderDaysMask(), user.getReminderDaysBefore())
                : NotificationService.selectedReminderDays(chat.getReminderDaysMask(), chat.getReminderDaysBefore());
    }

    private InlineKeyboardMarkup settingsKeyboard(boolean enabled) {
        List<InlineKeyboardRow> rows = new ArrayList<>();
        rows.add(new InlineKeyboardRow(button(
                enabled ? "🔕 Выключить напоминания" : "🔔 Включить напоминания",
                CallbackAction.TOGGLE_NOTIFICATIONS)));
        rows.add(new InlineKeyboardRow(
                button("🌍 Часовой пояс", CallbackAction.EDIT_TIMEZONE),
                button("⏰ Время напоминаний", CallbackAction.EDIT_NOTIFICATION_TIME)));
        rows.add(new InlineKeyboardRow(button("⚙️ Настройка напоминаний", CallbackAction.MULTIPLE_REMINDERS)));
        rows.add(new InlineKeyboardRow(menuButton()));
        return new InlineKeyboardMarkup(rows);
    }

    private String reminderDaysLabel(int days) {
        return switch (days) {
            case 1 -> "за 1 день";
            case 2 -> "за 2 дня";
            case 3 -> "за 3 дня";
            case 4 -> "за 4 дня";
            case 5 -> "за 5 дней";
            case 6 -> "за 6 дней";
            default -> "за " + days + " дн.";
        };
    }

    private String reminderDaysSummary(List<Integer> days) {
        if (days.isEmpty()) return "не выбрано";
        List<String> labels = new ArrayList<>();
        for (int i = days.size() - 1; i >= 0; i--) labels.add(reminderDaysLabel(days.get(i)));
        return String.join(", ", labels);
    }

    private String reminderDayButtonLabel(int days, boolean selected) {
        String label = reminderDaysLabel(days);
        label = Character.toUpperCase(label.charAt(0)) + label.substring(1);
        return (selected ? "✅ " : "❌ ") + label;
    }

    private String mskLabel(String zoneId) {
        int offsetSeconds = ZonedDateTime.now(ZoneId.of(zoneId)).getOffset().getTotalSeconds();
        int diffMinutes = Math.floorDiv(offsetSeconds - 3 * 3600, 60);
        if (diffMinutes == 0) return "МСК";
        int absolute = Math.abs(diffMinutes);
        String minutes = absolute % 60 == 0 ? "" : String.format(Locale.ROOT, ":%02d", absolute % 60);
        return "МСК" + (diffMinutes > 0 ? "+" : "-") + (absolute / 60) + minutes;
    }

    private String mskOffsetLabel(int offsetHours) {
        if (offsetHours == 0) return "МСК";
        return "МСК" + (offsetHours > 0 ? "+" : "") + offsetHours;
    }

    private boolean ensureCanChangeSettings(long chatId, Integer messageId, long userId, Chat chat) throws Exception {
        if (chat == null || isGroupAdmin(chatId, userId)) return true;
        edit(chatId, messageId, "Изменять настройки группы могут только администраторы.", backKeyboard());
        return false;
    }

    private void toggleNotifications(long chatId, Integer messageId, long userId,
                                     User user, Chat chat) throws Exception {
        if (!ensureCanChangeSettings(chatId, messageId, userId, chat)) return;
        if (chat == null) {
            user.setNotificationsEnabled(!user.isNotificationsEnabled());
            user = spaceService.saveUser(user);
            notificationService.reschedulePersonal(user);
        } else {
            chat.setNotificationsEnabled(!chat.isNotificationsEnabled());
            chat = spaceService.saveChat(chat);
            notificationService.rescheduleGroup(chat);
        }
        showSettings(chatId, user, chat, messageId);
    }

    private void setTimeZone(long chatId, Integer messageId, long userId,
                             User user, Chat chat, String zoneId) throws Exception {
        if (!ensureCanChangeSettings(chatId, messageId, userId, chat)) return;
        ZoneId zone = ZoneId.of(zoneId);
        if (chat == null) {
            user.setTimezone(zone.getId());
            user = spaceService.saveUser(user);
            notificationService.reschedulePersonal(user);
        } else {
            chat.setTimezone(zone.getId());
            chat = spaceService.saveChat(chat);
            notificationService.rescheduleGroup(chat);
        }
        showSettings(chatId, user, chat, messageId);
    }

    private void showReminderDaysPicker(long chatId, Integer messageId, User user, Chat chat) throws Exception {
        List<Integer> selected = selectedReminderDays(user, chat);
        String text = heading("⚙️ Настройка напоминаний") + "\n\n"
                + "Выберите дни, за которые нужно напоминать о сроке. Нажмите на день, чтобы включить или отключить напоминание.\n\n"
                + "<b>Выбрано:</b> " + escapeHtml(reminderDaysSummary(selected)) + ".\n"
                + "В день сдачи придёт отдельное напоминание.";
        List<InlineKeyboardRow> rows = new ArrayList<>();
        for (int first = NotificationService.MIN_REMINDER_DAYS_BEFORE;
             first <= NotificationService.MAX_REMINDER_DAYS_BEFORE; first += 2) {
            InlineKeyboardRow row = new InlineKeyboardRow();
            row.add(button(reminderDayButtonLabel(first, selected.contains(first)),
                    CallbackAction.SET_REMINDER_DAYS, first));
            row.add(button(reminderDayButtonLabel(first + 1, selected.contains(first + 1)),
                    CallbackAction.SET_REMINDER_DAYS, first + 1));
            rows.add(row);
        }
        rows.add(new InlineKeyboardRow(
                button("Все дни", CallbackAction.ALL_REMINDER_DAYS),
                button("Готово", CallbackAction.SETTINGS)));
        edit(chatId, messageId, text, new InlineKeyboardMarkup(rows));
    }

    private void toggleReminderDay(long chatId, Integer messageId, long userId,
                                   User user, Chat chat, int days) throws Exception {
        if (!ensureCanChangeSettings(chatId, messageId, userId, chat)) return;
        if (chat == null) {
            user.setReminderDaysMask(NotificationService.toggleReminderDay(
                    user.getReminderDaysMask(), user.getReminderDaysBefore(), days));
            user = spaceService.saveUser(user);
            notificationService.reschedulePersonal(user);
        } else {
            chat.setReminderDaysMask(NotificationService.toggleReminderDay(
                    chat.getReminderDaysMask(), chat.getReminderDaysBefore(), days));
            chat = spaceService.saveChat(chat);
            notificationService.rescheduleGroup(chat);
        }
        showReminderDaysPicker(chatId, messageId, user, chat);
    }

    private void toggleAllReminderDays(long chatId, Integer messageId, long userId,
                                       User user, Chat chat) throws Exception {
        if (!ensureCanChangeSettings(chatId, messageId, userId, chat)) return;
        int allDays = NotificationService.allReminderDaysMask();
        if (chat == null) {
            int current = NotificationService.effectiveReminderDaysMask(
                    user.getReminderDaysMask(), user.getReminderDaysBefore());
            user.setReminderDaysMask(current == allDays ? 0 : allDays);
            user = spaceService.saveUser(user);
            notificationService.reschedulePersonal(user);
        } else {
            int current = NotificationService.effectiveReminderDaysMask(
                    chat.getReminderDaysMask(), chat.getReminderDaysBefore());
            chat.setReminderDaysMask(current == allDays ? 0 : allDays);
            chat = spaceService.saveChat(chat);
            notificationService.rescheduleGroup(chat);
        }
        showReminderDaysPicker(chatId, messageId, user, chat);
    }

    private void showTimeZonePicker(long chatId, Integer messageId, String currentZone) throws Exception {
        String text = heading("🌍 Часовой пояс") + "\n\nСейчас: <b>" + mskLabel(currentZone)
                + "</b>.\nВыберите новый часовой пояс. Он применится сразу."
                + "\nРазница указана относительно московского времени.";
        List<InlineKeyboardRow> rows = new ArrayList<>();
        boolean mskOnBottom = TIME_ZONE_OPTIONS.size() % 2 != 0;
        List<TimeZoneOption> gridZones = mskOnBottom
                ? TIME_ZONE_OPTIONS.stream().filter(option -> option.mskOffset() != 0).toList()
                : TIME_ZONE_OPTIONS;
        int rowsCount = (gridZones.size() + 1) / 2;
        for (int rowIndex = 0; rowIndex < rowsCount; rowIndex++) {
            InlineKeyboardRow row = new InlineKeyboardRow();
            TimeZoneOption left = gridZones.get(rowIndex);
            row.add(button(mskOffsetLabel(left.mskOffset()), CallbackAction.SET_TIMEZONE, left.zoneId()));
            int rightIndex = rowsCount + rowIndex;
            if (rightIndex < gridZones.size()) {
                TimeZoneOption right = gridZones.get(rightIndex);
                row.add(button(mskOffsetLabel(right.mskOffset()), CallbackAction.SET_TIMEZONE, right.zoneId()));
            }
            rows.add(row);
        }
        if (mskOnBottom) {
            rows.add(new InlineKeyboardRow(button("МСК", CallbackAction.SET_TIMEZONE, "Europe/Moscow")));
        }
        rows.add(new InlineKeyboardRow(button("← К настройкам", CallbackAction.SETTINGS)));
        edit(chatId, messageId, text, new InlineKeyboardMarkup(rows));
    }

    private InlineKeyboardMarkup backToSettingsKeyboard() {
        return new InlineKeyboardMarkup(List.of(
                new InlineKeyboardRow(button("← К настройкам", CallbackAction.SETTINGS))));
    }

    private void startNotificationTimeEdit(DialogSession session, User user, Chat chat,
                                           boolean group, long chatId, Integer messageId) throws Exception {
        LocalTime current = chat == null ? user.getNotificationTime() : chat.getNotificationTime();
        session.reset();
        session.setState(DialogState.SETTINGS_WAIT_NOTIFICATION_TIME);
        session.setMessageId(messageId);
        String prompt = notificationTimePrompt(current);
        Integer delivered = edit(chatId, messageId, prompt, backToSettingsKeyboard());
        if (delivered != null) session.setMessageId(delivered);
    }

    private String notificationTimePrompt(LocalTime current) {
        return heading("⏰ Время напоминаний") + "\n\n"
                + "Укажите время, в которое присылать напоминания."
                + " Например: 09:30, 16:00, 18.00 или просто 18."
                + "\n\nСейчас: <b>" + current.format(TIME_FORMAT) + "</b>.";
    }

    private void handleNotificationTimeInput(Message message, DialogSession session, boolean group) throws Exception {
        long chatId = message.getChatId();
        long userId = message.getFrom().getId();
        if (group && !isGroupAdmin(chatId, userId)) {
            session.reset();
            return;
        }
        User user = spaceService.getOrCreateUser(userId, message.getFrom().getUserName());
        Chat chat = group ? spaceService.getOrCreateChat(chatId, message.getChat().getTitle()) : null;
        LocalTime parsed;
        try {
            parsed = NotificationTimeParser.parse(message.getText());
        } catch (IllegalArgumentException invalidTime) {
            showNotificationTimeRetry(chatId, session, group, invalidTime.getMessage(),
                    chat == null ? user.getNotificationTime() : chat.getNotificationTime());
            return;
        }
        if (chat == null) {
            user.setNotificationTime(parsed);
            user = spaceService.saveUser(user);
            notificationService.reschedulePersonal(user);
        } else {
            chat.setNotificationTime(parsed);
            chat = spaceService.saveChat(chat);
            notificationService.rescheduleGroup(chat);
        }
        Integer settingsMessageId = session.getMessageId();
        Integer promptMessageId = session.getPromptMessageId();
        session.reset();
        if (group) deleteMessage(chatId, promptMessageId);
        Integer delivered = showSettings(chatId, user, chat, settingsMessageId);
        rememberNavigationMessage(chatId, userId, group, delivered);
    }

    private void showNotificationTimeRetry(long chatId, DialogSession session, boolean group,
                                           String error, LocalTime current) throws Exception {
        Integer settingsMessageId = session.getMessageId();
        String retry = escapeHtml(error) + "\n\n" + notificationTimePrompt(current);
        Integer delivered = edit(chatId, settingsMessageId, retry, backToSettingsKeyboard());
        if (delivered != null) session.setMessageId(delivered);
    }

    private void expireGroupDialogs(long chatId) {
        Instant cutoff = Instant.now().minus(GROUP_DIALOG_TTL);
        for (DialogSessionStore.ActiveDialog dialog : sessions.findActiveGroup(chatId)) {
            if (!dialog.session().getUpdatedAt().isBefore(cutoff)) continue;
            sessions.clear(chatId, dialog.userId());
            deleteMessage(chatId, dialog.session().getPromptMessageId());
            deleteMessage(chatId, dialog.session().getMessageId());
        }
    }

    private void deleteMessage(long chatId, Integer messageId) {
        if (messageId == null) return;
        try {
            telegramClient.execute(DeleteMessage.builder().chatId(chatId).messageId(messageId).build());
        } catch (Exception ignored) {
            // Сообщение могло уже быть удалено или стать недоступным — настройку это не ломает.
        }
    }

    private Integer deliverListMessage(long chatId, Integer editMessageId, String text) throws Exception {
        return deliverListMessage(chatId, editMessageId, text, false);
    }

    private Integer deliverListMessage(long chatId, Integer editMessageId, String text,
                                       boolean notifyInGroup) throws Exception {
        if (editMessageId != null) return edit(chatId, editMessageId, text, backKeyboard());
        Message sent = send(chatId, text, backKeyboard(), notifyInGroup);
        return sent == null ? null : sent.getMessageId();
    }

    private void appendNumberedTask(StringBuilder text, int number, Homework task, User user, Chat chat,
                                    boolean showSubject, boolean showDueDate, boolean showDoneMark) {
        text.append("\n\n<b>").append(number).append(".</b>");
        if (showDoneMark && homeworkService.isDone(task, user)) text.append(" ✅");
        text.append("\n").append(quoteTaskDescription(homeworkBody(task, showSubject)));
        String deadline = homeworkDeadline(task, showDueDate);
        if (!deadline.isEmpty()) text.append("\n").append(deadline);
    }

    private static String quoteTaskDescription(String value) {
        return "<blockquote>" + value + "</blockquote>";
    }

    private int appendSubjectGroupedTasks(StringBuilder text, int number, List<Homework> tasks,
                                          User user, Chat chat, boolean showDueDate,
                                          List<Long> homeworkIds) {
        Map<String, List<Homework>> bySubject = new LinkedHashMap<>();
        for (Homework task : tasks) {
            bySubject.computeIfAbsent(task.getSubject().getName(), ignored -> new ArrayList<>()).add(task);
        }
        for (Map.Entry<String, List<Homework>> group : bySubject.entrySet()) {
            text.append("\n\n").append(heading("📖 Предмет: " + group.getKey()));
            for (Homework task : group.getValue()) {
                appendNumberedTask(text, number++, task, user, chat, false, showDueDate, chat == null);
                homeworkIds.add(task.getId());
            }
        }
        return number;
    }

    private void appendCompletionHint(StringBuilder text) {
        text.append("\n\n━━━━━━━━━━━━\n");
        text.append("<b>Как отметить задания выполненными:</b> отправьте их номера через запятую. Например: 1, 3.");
    }

    private void rememberNumberedList(long chatId, long userId, HomeworkListView view, LocalDate date,
                                      Long subjectId, Integer messageId, List<Long> homeworkIds) {
        ListContextKey key = new ListContextKey(chatId, userId);
        if (messageId == null) {
            numberedLists.remove(key);
            return;
        }
        if (homeworkIds.isEmpty()) {
            numberedLists.remove(key);
            numberedLists.entrySet().removeIf(entry -> entry.getKey().chatId() == chatId
                    && entry.getValue().messageId() == messageId);
            return;
        }
        NumberedHomeworkList snapshot = new NumberedHomeworkList(
                view, date, subjectId, messageId, List.copyOf(homeworkIds));
        // В группе сообщение общее: после перерисовки номера должны одинаково
        // пониматься у всех, у кого открыт этот же список.
        numberedLists.replaceAll((contextKey, old) -> contextKey.chatId() == chatId
                && old.messageId() == messageId ? snapshot : old);
        numberedLists.put(key, snapshot);
    }

    private void clearNumberedList(long chatId, long userId) {
        numberedLists.remove(new ListContextKey(chatId, userId));
    }

    private void clearNumberedListsForMessage(long chatId, Integer messageId) {
        if (messageId == null) return;
        numberedLists.entrySet().removeIf(entry -> entry.getKey().chatId() == chatId
                && entry.getValue().messageId() == messageId);
    }

    private boolean looksLikeHomeworkNumbers(String text) {
        return text != null && text.strip().matches("\\d+(?:[\\s,;]+\\d+)*");
    }

    private boolean tryHandleHomeworkNumbers(Message message, boolean group) throws Exception {
        if (group) return false;
        long chatId = message.getChatId();
        long userId = message.getFrom().getId();
        NumberedHomeworkList list = numberedLists.get(new ListContextKey(chatId, userId));
        if (list == null || !looksLikeHomeworkNumbers(message.getText())) return false;

        List<Integer> numbers = new ArrayList<>();
        try {
            for (String part : message.getText().strip().split("[\\s,;]+")) {
                numbers.add(Integer.parseInt(part));
            }
        } catch (NumberFormatException invalidNumber) {
            send(chatId, "Не удалось распознать номера. Отправьте их через запятую, например: 1, 3.");
            return true;
        }

        List<Integer> uniqueNumbers = numbers.stream().distinct().toList();
        int total = list.homeworkIds().size();
        Integer invalidNumber = uniqueNumbers.stream().filter(n -> n < 1 || n > total).findFirst().orElse(null);
        if (invalidNumber != null) {
            String available = total == 1
                    ? "В этом списке доступен только номер 1."
                    : "Можно указать номера от 1 до " + total + ".";
            send(chatId, "В списке нет задания под номером " + invalidNumber + ". " + available);
            return true;
        }

        User user = spaceService.getOrCreateUser(userId, message.getFrom().getUserName());
        Chat chat = group ? spaceService.getOrCreateChat(chatId, message.getChat().getTitle()) : null;
        for (Integer number : uniqueNumbers) {
            Homework homework = homeworkService.findById(list.homeworkIds().get(number - 1)).orElse(null);
            if (homework == null || !belongsToSpace(homework, user, chat)) continue;
            homeworkService.markDone(homework, user);
        }
        rerenderNumberedList(list, chatId, user, chat);
        return true;
    }

    private void rerenderNumberedList(NumberedHomeworkList list, long chatId, User user, Chat chat) throws Exception {
        switch (list.view()) {
            case TODAY -> showTasks(chatId, user, chat, list.date(), "Задания на сегодня",
                    list.messageId(), HomeworkListView.TODAY);
            case TOMORROW -> showTasks(chatId, user, chat, list.date(), "Задания на завтра",
                    list.messageId(), HomeworkListView.TOMORROW);
            case WEEK -> showWeek(chatId, user, chat, list.messageId(), list.date());
            case ALL -> showAll(chatId, user, chat, list.messageId());
            case SUBJECT -> showSubject(chatId, user, chat, list.subjectId(), list.messageId());
            case COMPLETED_SUBJECT -> showCompletedSubject(chatId, user, chat, list.subjectId(), list.messageId());
            case ALL_COMPLETED -> showAllCompleted(chatId, user, chat, list.messageId());
        }
    }

    private void sendHomeworkList(long chatId, String title, List<Homework> tasks, User user, Chat chat) throws Exception {
        sendHomeworkList(chatId, null, false, true, title, tasks, user, chat);
    }

    private void sendHomeworkList(long chatId, Integer editMessageId, String title,
                                  List<Homework> tasks, User user, Chat chat) throws Exception {
        sendHomeworkList(chatId, editMessageId, true, false, title, tasks, user, chat);
    }

    private void sendHomeworkList(long chatId, Integer editMessageId, boolean withBack,
                                  boolean showDueDateInCards, String title,
                                  List<Homework> tasks, User user, Chat chat) throws Exception {
        boolean hasTasks = !tasks.isEmpty();
        String header = heading(title) + (hasTasks ? "" : "\nПока заданий нет. ✨");
        InlineKeyboardMarkup headerMarkup = withBack && !hasTasks ? backKeyboard() : EMPTY_KEYBOARD;
        if (editMessageId != null) edit(chatId, editMessageId, header, headerMarkup);
        else if (withBack && !hasTasks) send(chatId, header, headerMarkup);
        else send(chatId, header);

        for (Homework task : tasks) {
            boolean done = chat == null && homeworkService.isDone(task, user);
            Message sent = send(chatId, homeworkText(task, user, chat, true, showDueDateInCards),
                    homeworkKeyboard(task, done));
            if (!showDueDateInCards) rememberDatedCard(chatId, sent);
        }
        if (withBack && hasTasks) sendMenuFooter(chatId);
    }

    private void sendDatedHomeworkList(long chatId, LocalDate date, List<Homework> tasks, User user, Chat chat) throws Exception {
        send(chatId, heading("📅 " + date.format(DATE_FORMAT) + ":"));
        for (Homework task : tasks) {
            boolean done = chat == null && homeworkService.isDone(task, user);
            Message sent = send(chatId, homeworkText(task, user, chat, true, false),
                    homeworkKeyboard(task, done));
            rememberDatedCard(chatId, sent);
        }
    }

    private void rememberDatedCard(long chatId, Message sent) {
        if (sent != null && sent.getMessageId() != null) {
            datedCards.add(new CardKey(chatId, sent.getMessageId()));
        }
    }

    private boolean isDatedCard(long chatId, Integer messageId) {
        return messageId != null && datedCards.contains(new CardKey(chatId, messageId));
    }

    private void rememberSubjectGroupedCard(long chatId, Message sent) {
        if (sent == null || sent.getMessageId() == null) return;
        CardKey key = new CardKey(chatId, sent.getMessageId());
        datedCards.add(key);
        subjectGroupedCards.add(key);
    }

    private boolean isSubjectGroupedCard(long chatId, Integer messageId) {
        return messageId != null && subjectGroupedCards.contains(new CardKey(chatId, messageId));
    }

    private void forgetCardView(long chatId, Integer messageId) {
        if (messageId == null) return;
        CardKey key = new CardKey(chatId, messageId);
        datedCards.remove(key);
        subjectGroupedCards.remove(key);
    }

    private void editHomeworkCard(long chatId, Integer editMessageId, Homework task, User user, Chat chat,
                                  boolean done, boolean showDueDate, boolean showSubject) throws Exception {
        edit(chatId, editMessageId, homeworkText(task, user, chat, showSubject, showDueDate),
                homeworkKeyboard(task, done));
    }

    private String homeworkText(Homework task, User user, Chat chat,
                                boolean showSubject, boolean showDueDate) {
        String body = homeworkBody(task, showSubject);
        String deadline = homeworkDeadline(task, showDueDate);
        return deadline.isEmpty() ? body : body + "\n" + deadline;
    }

    private String homeworkBody(Homework task, boolean showSubject) {
        StringBuilder text = new StringBuilder();
        if (showSubject) text.append("📖 <b>Предмет: ").append(escapeHtml(task.getSubject().getName())).append("</b>\n");
        text.append(escapeHtml(task.getDescription()));
        return text.toString();
    }

    private String homeworkDeadline(Homework task, boolean showDueDate) {
        if (task.getDueDate() != null) {
            if (showDueDate) {
                return "<b>Сдать до:</b> " + escapeHtml(dueLabel(task.getDueDate(), task.getDueTime()));
            } else if (task.getDueTime() != null) {
                return "<b>Время:</b> " + task.getDueTime().format(TIME_FORMAT);
            }
        }
        return "";
    }

    private InlineKeyboardMarkup homeworkKeyboard(Homework task, boolean done) {
        List<InlineKeyboardButton> actions = new ArrayList<>();
        actions.add(button(done ? "Снять отметку" : "Выполнено ✅", CallbackAction.TOGGLE_DONE, task.getId()));
        return keyboard(actions);
    }

    private void toggleDone(long chatId, Integer messageId, User user, Chat chat, long homeworkId) throws Exception {
        Homework homework = homeworkService.findById(homeworkId).orElse(null);
        if (homework == null || !belongsToSpace(homework, user, chat)) {
            edit(chatId, messageId, "Задание не найдено.", backKeyboard());
            return;
        }
        boolean done = homeworkService.toggleDone(homework, user);
        editHomeworkCard(chatId, messageId, homework, user, chat, done,
                !isDatedCard(chatId, messageId),
                !isSubjectGroupedCard(chatId, messageId));
    }

    private boolean belongsToSpace(Homework homework, User user, Chat chat) {
        Subject subject = homework.getSubject();
        if (chat == null) return subject.getUser() != null && user.getId().equals(subject.getUser().getId());
        return subject.getChat() != null && chat.getId().equals(subject.getChat().getId());
    }

    private boolean isGroupAdmin(long chatId, long userId) throws Exception {
        ChatMember member = telegramClient.execute(GetChatMember.builder().chatId(chatId).userId(userId).build());
        return "creator".equals(member.getStatus()) || "administrator".equals(member.getStatus());
    }

    private void requestInput(long chatId, String text, boolean group) throws Exception {
        if (group) ask(chatId, text);
        else send(chatId, text, backKeyboard());
    }

    private Message ask(long chatId, String text) throws Exception {
        ForceReplyKeyboard forceReply = new ForceReplyKeyboard();
        forceReply.setForceReply(true);
        forceReply.setSelective(true);
        SendMessage request = SendMessage.builder().chatId(Long.toString(chatId)).text(text)
                .parseMode(ParseMode.HTML)
                .disableNotification(chatId < 0)
                .replyMarkup(forceReply).build();
        return telegramClient.execute(request);
    }

    private Message send(long chatId, String text) throws Exception { return send(chatId, text, null, false); }
    private Message send(long chatId, String text, org.telegram.telegrambots.meta.api.objects.replykeyboard.ReplyKeyboard markup) throws Exception {
        return send(chatId, text, markup, false);
    }
    private Message send(long chatId, String text,
                         org.telegram.telegrambots.meta.api.objects.replykeyboard.ReplyKeyboard markup,
                         boolean notifyInGroup) throws Exception {
        SendMessage request = SendMessage.builder().chatId(Long.toString(chatId)).text(text)
                .parseMode(ParseMode.HTML).replyMarkup(markup)
                .disableNotification(chatId < 0 && !notifyInGroup).build();
        return telegramClient.execute(request);
    }

    private Integer edit(long chatId, Integer messageId, String text, InlineKeyboardMarkup markup) throws Exception {
        GroupMove move = groupMove.get();
        if (move != null) {
            Message sent = markup == null || markup == EMPTY_KEYBOARD
                    ? send(chatId, text) : send(chatId, text, markup);
            Integer delivered = sent == null ? null : sent.getMessageId();
            if (delivered != null) {
                move.lastMessageId = delivered;
                deleteMessage(chatId, messageId);
            }
            return delivered;
        }
        if (messageId == null) {
            Message sent = markup == EMPTY_KEYBOARD ? send(chatId, text) : send(chatId, text, markup);
            return sent == null ? null : sent.getMessageId();
        }
        try {
            EditMessageText request = EditMessageText.builder()
                    .chatId(chatId)
                    .messageId(messageId)
                    .text(text)
                    .parseMode(ParseMode.HTML)
                    .replyMarkup(markup)
                    .build();
            telegramClient.execute(request);
            return messageId;
        } catch (Exception exception) {
            String reason = exception.getMessage();
            if (reason != null && reason.toLowerCase(Locale.ROOT).contains("message is not modified")) {
                return messageId;
            }
            // Сообщение могло быть уже недоступно для редактирования — тогда отправляем ответ заново.
            Message sent = markup == EMPTY_KEYBOARD ? send(chatId, text) : send(chatId, text, markup);
            return sent == null ? null : sent.getMessageId();
        }
    }

    private void answerCallback(String callbackId, String text) throws Exception {
        AnswerCallbackQuery request = AnswerCallbackQuery.builder().callbackQueryId(callbackId).text(text).build();
        telegramClient.execute(request);
    }

    private InlineKeyboardMarkup keyboard(List<InlineKeyboardButton> buttons) {
        List<InlineKeyboardRow> rows = buttons.stream().map(InlineKeyboardRow::new).toList();
        return new InlineKeyboardMarkup(rows);
    }
    private InlineKeyboardButton button(String text, CallbackAction action) {
        return InlineKeyboardButton.builder().text(text).callbackData(CallbackData.of(action).encode()).build();
    }
    private InlineKeyboardButton button(String text, CallbackAction action, long id) {
        return InlineKeyboardButton.builder().text(text).callbackData(CallbackData.of(action, id).encode()).build();
    }
    private InlineKeyboardButton button(String text, CallbackAction action, String payload) {
        return InlineKeyboardButton.builder().text(text).callbackData(CallbackData.of(action, payload).encode()).build();
    }

    private boolean isCompletionAction(CallbackAction action) {
        return switch (action) {
            case COMPLETED, ALL_COMPLETED, OPEN_COMPLETED_SUBJECT, COMPLETED_SUBJECTS_PAGE, TOGGLE_DONE -> true;
            default -> false;
        };
    }

    private boolean isDraftOnlyAction(CallbackAction action) {
        return switch (action) {
            case SAVE_PENDING, EDIT_PENDING, CANCEL_PENDING, NO_DUE,
                 EDIT_PENDING_DEADLINE, EDIT_PENDING_SUBJECT,
                 SELECT_SUBJECT, ADD_SUBJECT, SUBJECTS_PAGE -> true;
            default -> false;
        };
    }

    private boolean keepsMessageWhileEditing(DialogState state) {
        return switch (state) {
            case ADD_WAIT_DESCRIPTION, EDIT_WAIT_SUBJECT, EDIT_WAIT_SUBJECT_NAME,
                 EDIT_WAIT_DEADLINE -> true;
            default -> false;
        };
    }

    private boolean isGroup(MaybeInaccessibleMessage message) {
        String type = message.getChat().getType();
        return "group".equals(type) || "supergroup".equals(type);
    }
    private boolean isReplyToBot(Message message) {
        return message.getReplyToMessage() != null && message.getReplyToMessage().getFrom() != null
                && Boolean.TRUE.equals(message.getReplyToMessage().getFrom().getIsBot());
    }
    private boolean isRelevantGroupMessage(Message message) {
        if (BotCommand.from(message.getText()).isPresent() || isReplyToBot(message)) return true;
        return message.getEntities() != null && message.getEntities().stream().anyMatch(e -> "mention".equals(e.getType()));
    }
    private ZoneId zone(User user, Chat chat) { return ZoneId.of(chat == null ? user.getTimezone() : chat.getTimezone()); }
    private ZoneId currentZone(Message message) {
        try {
            if (isGroup(message)) return ZoneId.of(spaceService.getChat(message.getChatId()).getTimezone());
            return ZoneId.of(spaceService.getUser(message.getFrom().getId()).getTimezone());
        } catch (Exception ignored) { return ZoneId.systemDefault(); }
    }
    private String startText(boolean group) {
        String hello = group
                ? "«Домашка» подключена к группе! Все участники могут просматривать задания, а добавлять их - администраторы."
                : "Привет! Я «Домашка» - помогу записывать задания и напоминать о сроках. 📚";
        return hello + "\n\nОткройте /menu, чтобы перейти к разделам, или /help, чтобы посмотреть команды.";
    }

    private String helpText(boolean group) {
        String behavior = group
                ? "Добавлять задания могут только администраторы. Обычные сообщения бот не обрабатывает."
                : "В группах добавлять задания могут только администраторы. Бот реагирует на команды, ответы на свои сообщения и упоминания. В личном чате можно также отправить номера заданий из последнего списка.";
        String text = "<b>Команды «Домашки»</b>\n/start - запустить бота\n/restart - начать текущий диалог заново\n/menu - открыть меню\n/add - добавить задание\n/today - задания на сегодня\n/tomorrow - задания на завтра\n/week - задания на ближайшие 7 дней\n/dom - все задания\n/subjects - список предметов\n/settings - настройки\n\n"
                + behavior + "\n"
                + "<b>Как добавить задание одним сообщением:</b>\n"
                + "/add [Название предмета]\n[Описание задания]\n[Дата] [Время]\n"
                + "Время указывать необязательно. Подойдут форматы: 18:00, 18.00, 18-00 или 18.\n"
                + "Вопросы и предложения: @Ujyljy_18";
        if (!group) {
            text += "\n\n<b>Отметить задания выполненными:</b> отправьте их номера через запятую. Например: 1, 3.";
        }
        return text;
    }
    private long extractChatId(Update update) {
        if (update.hasMessage() && update.getMessage().getChatId() != null) return update.getMessage().getChatId();
        if (update.hasCallbackQuery() && update.getCallbackQuery().getMessage() != null) return update.getCallbackQuery().getMessage().getChatId();
        return 0;
    }
}
