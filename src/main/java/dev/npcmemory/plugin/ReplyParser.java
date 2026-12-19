package dev.npcmemory.plugin;

import java.util.regex.Pattern;

/**
 * Defence in depth on the plugin side: the backend already strips the action line and formats
 * the reply, but nothing from the network is ever shown or acted on without passing through here.
 */
public final class ReplyParser {

    // Any [[...]] tag, inline or on its own line: the model is told to write [[do: look_at]] but
    // sometimes writes [[do: look at]] or appends it to the sentence. Backend already strips it;
    // this is the second wall.
    private static final Pattern ACTION_LINE = Pattern.compile("\\[\\[.*?\\]\\]");

    private ReplyParser() {
    }

    /** Strip formatting, mentions and action tags, collapse whitespace, truncate. */
    public static String clean(String raw, int maxChars) {
        if (raw == null) return "";
        // Strip Minecraft section formatting pairs (§c, §r, ...), not just the § symbol.
        String s = raw.replaceAll("\\u00a7.", "");
        s = ACTION_LINE.matcher(s).replaceAll("");
        // Turn control characters (newlines, NUL, tabs) into spaces before collapsing.
        s = s.replaceAll("[\\x00-\\x1F\\x7F]", " ");
        s = s.replaceAll("@(here|everyone)", "");
        s = s.replace("`", "").replace("*", "");
        // Strip markdown emphasis underscores but keep them inside names like Adam_2.
        s = s.replaceAll("(?<![A-Za-z0-9])_+|_+(?![A-Za-z0-9])", "");
        s = s.replaceAll("\\s+", " ");
        s = s.replaceAll("\\s+([,.!?;:])", "$1").trim();
        int limit = Math.max(4, maxChars);
        if (s.length() > limit) {
            String cut = s.substring(0, Math.max(0, limit - 3));
            int sp = cut.lastIndexOf(' ');
            if (sp > 0) cut = cut.substring(0, sp);
            s = cut.stripTrailing() + "...";
        }
        return s;
    }

    /** Whitelist for actions coming back from the backend. */
    public static boolean allowedAction(String type) {
        return "look_at".equals(type) || "walk_to".equals(type);
    }
}
