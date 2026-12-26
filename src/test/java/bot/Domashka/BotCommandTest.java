package bot.Domashka;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BotCommandTest {

    @Test
    void recognizesAllCommands() {
        List<BotCommand> expected = List.of(
                BotCommand.START,
                BotCommand.RESTART,
                BotCommand.HELP,
                BotCommand.MENU,
                BotCommand.ADD,
                BotCommand.TODAY,
                BotCommand.TOMORROW,
                BotCommand.WEEK,
                BotCommand.DOM,
                BotCommand.SUBJECTS,
                BotCommand.SETTINGS
        );

        assertEquals(expected, List.of(BotCommand.values()));
        for (BotCommand command : expected) {
            assertEquals(Optional.of(command), BotCommand.from(command.getCommand()), command.name());
            assertTrue(command.getCommand().startsWith("/"), command.name());
            assertFalse(command.getDescription().isBlank(), command.name());
        }
    }

    @Test
    void recognizesCommandAddressedToBot() {
        for (BotCommand command : BotCommand.values()) {
            String addressed = command.getCommand() + "@DomashkaBot";
            assertEquals(Optional.of(command), BotCommand.from(addressed), addressed);
            assertEquals(Optional.of(command), BotCommand.from(addressed + " аргумент"), addressed);
        }
    }

    @Test
    void ignoresArgumentsAfterCommand() {
        assertEquals(Optional.of(BotCommand.ADD), BotCommand.from("/add алгебра №5 завтра"));
        assertEquals(Optional.of(BotCommand.ADD), BotCommand.from("/add friend"));
        assertEquals(Optional.of(BotCommand.ADD), BotCommand.from("/add@DomashkaBot алгебра №5 завтра 18:00"));
        assertEquals(Optional.of(BotCommand.ADD), BotCommand.from("/add\tалгебра №5"));
        assertEquals(Optional.of(BotCommand.HELP), BotCommand.from("/help /add"));
        assertEquals(Optional.of(BotCommand.HELP), BotCommand.from("/help@any_bot /menu"));
    }

    @Test
    void trimsSpacesAndIgnoresCase() {
        assertEquals(Optional.of(BotCommand.START), BotCommand.from("   /start   "));
        assertEquals(Optional.of(BotCommand.HELP), BotCommand.from("\t/HeLp\n"));
        assertEquals(Optional.of(BotCommand.ADD), BotCommand.from("  /ADD@dOmAsHkAbOt  алгебра №5"));
        assertEquals(Optional.of(BotCommand.SETTINGS), BotCommand.from("/Settings"));
    }

    @Test
    void rejectsUnknownCommandsPlainTextAndMalformedMentions() {
        List<String> invalid = List.of(
                "",
                "   ",
                "help",
                "привет",
                "/",
                "/unknown",
                "/adds",
                "/startle",
                "/add@",
                "/@DomashkaBot",
                "/add@DomashkaBot@extra",
                "/add:",
                "//add"
        );

        for (String text : invalid) {
            assertTrue(BotCommand.from(text).isEmpty(), '"' + text + '"');
        }
        assertTrue(BotCommand.from(null).isEmpty());
    }
}
