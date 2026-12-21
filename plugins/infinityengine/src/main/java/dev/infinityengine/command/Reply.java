package dev.infinityengine.command;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import org.bukkit.command.CommandSender;

/**
 * Every /ie answer is one line: "IE " and a JSON object, so Claude can read it from RCON. Replies stay
 * under 4 KB (Doc.md 5.4); long lists are paged by the caller.
 */
public final class Reply {
    static final int MAX_BYTES = 4096;
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().serializeSpecialFloatingPointValues().create();

    private final Map<String, Object> fields = new LinkedHashMap<>();

    private Reply(boolean ok) {
        fields.put("ok", ok);
    }

    public static Reply ok() {
        return new Reply(true);
    }

    public static Reply error(String message) {
        return new Reply(false).with("error", message);
    }

    public Reply with(String key, Object value) {
        fields.put(key, value);
        return this;
    }

    public String line() {
        String json = GSON.toJson(fields);
        if (json.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES - 3) {
            return "IE " + GSON.toJson(Map.of("ok", false, "error", "reply over 4 KB; use a page number"));
        }
        return "IE " + json;
    }

    public void send(CommandSender sender) {
        sender.sendMessage(line());
    }
}
