package dev.npcmemory.plugin;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReplyParserTest {

    @Test
    void stripsTagsFormattingMentionsAndControlChars() {
        String out = ReplyParser.clean("**Hello**\n@here @everyone `world`\u0000!\n[[do: look_at]]", 200);
        assertEquals("Hello world!", out);
    }

    @Test
    void keepsUnderscoresInsideNames() {
        assertEquals("Welcome back, Adam_2!", ReplyParser.clean("Welcome back, _Adam_2_!", 200));
        assertEquals("Hello there Adam_2", ReplyParser.clean("Hello _there_ Adam_2", 200));
    }

    @Test
    void stripsSectionSignsAndSpacesAround() {
        assertEquals("Hi there", ReplyParser.clean("\u00a7cHi\u00a7r  there", 200));
    }

    @Test
    void truncatesAtWordBoundary() {
        String out = ReplyParser.clean("word ".repeat(100), 200);
        assertTrue(out.length() <= 200);
        assertTrue(out.endsWith("..."));
        assertEquals("Hello...", ReplyParser.clean("Hello world", 8));
    }

    @Test
    void handlesTinyAndNullInput() {
        assertEquals("", ReplyParser.clean(null, 200));
        assertTrue(ReplyParser.clean("Hello", 2).length() <= 4);
    }

    @Test
    void actionWhitelist() {
        assertTrue(ReplyParser.allowedAction("look_at"));
        assertTrue(ReplyParser.allowedAction("walk_to"));
        assertFalse(ReplyParser.allowedAction("give_item"));
        assertFalse(ReplyParser.allowedAction("LOOK_AT"));
        assertFalse(ReplyParser.allowedAction(null));
    }
}
