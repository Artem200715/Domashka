package bot.func;

import bot.Domashka.DialogState;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

/** Временное состояние диалога. Хранится в памяти и сбрасывается при перезапуске. */
public final class DialogSession {
    private DialogState state = DialogState.IDLE;
    private Long subjectId;
    private String subjectName;
    private String description;
    private LocalDate dueDate;
    private LocalTime dueTime;
    private Integer messageId;
    private Integer promptMessageId;
    private Integer navigationMessageId;
    private Instant updatedAt = Instant.now();

    public DialogState getState() { return state; }
    public void setState(DialogState state) { this.state = state; }
    public Long getSubjectId() { return subjectId; }
    public void setSubjectId(Long subjectId) { this.subjectId = subjectId; }
    public String getSubjectName() { return subjectName; }
    public void setSubjectName(String subjectName) { this.subjectName = subjectName; }
    public LocalDate getDueDate() { return dueDate; }
    public void setDueDate(LocalDate dueDate) { this.dueDate = dueDate; }
    public LocalTime getDueTime() { return dueTime; }
    public void setDueTime(LocalTime dueTime) { this.dueTime = dueTime; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public Integer getMessageId() { return messageId; }
    public void setMessageId(Integer messageId) { this.messageId = messageId; }
    public Integer getPromptMessageId() { return promptMessageId; }
    public void setPromptMessageId(Integer promptMessageId) { this.promptMessageId = promptMessageId; }
    public Integer getNavigationMessageId() { return navigationMessageId; }
    public void setNavigationMessageId(Integer navigationMessageId) { this.navigationMessageId = navigationMessageId; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void touch() { updatedAt = Instant.now(); }

    public void reset() {
        state = DialogState.IDLE;
        subjectId = null;
        subjectName = null;
        description = null;
        dueDate = null;
        dueTime = null;
        messageId = null;
        promptMessageId = null;
        navigationMessageId = null;
    }
}
