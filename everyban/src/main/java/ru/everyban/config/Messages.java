package ru.everyban.config;

import net.kyori.adventure.text.Component;
import org.bukkit.configuration.file.FileConfiguration;
import ru.everyban.EveryBanPlugin;
import ru.everyban.model.PunishType;
import ru.everyban.model.Punishment;
import ru.everyban.util.Text;
import ru.everyban.util.TimeUtil;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Доступ к сообщениям: сначала messages/*.yml, затем config.yml. */
public final class Messages {

    private final EveryBanPlugin plugin;
    private Map<String, Object> overlay = new HashMap<>();

    public Messages(EveryBanPlugin plugin) {
        this.plugin = plugin;
    }

    public void setOverlay(Map<String, Object> overlay) {
        this.overlay = overlay == null ? new HashMap<>() : overlay;
    }

    /** Текст по пути: значение из messages/*.yml важнее config.yml. */
    public String raw(String path) {
        Object overridden = overlay.get(path);
        if (overridden instanceof List<?> list) {
            return String.join("\n", list.stream().map(String::valueOf).toList());
        }
        if (overridden != null) {
            return String.valueOf(overridden);
        }
        FileConfiguration config = plugin.getConfig();
        if (config.isList(path)) {
            return String.join("\n", config.getStringList(path));
        }
        String value = config.getString(path);
        return value == null ? "<red>[EveryBan] нет сообщения: " + path : value;
    }

    /**
     * Текст полноэкранного сообщения (бан/кик). Игра центрирует каждую строку сама,
     * поэтому ведущие пробелы из шаблона убираем — иначе текст уезжает вправо.
     */
    public String screen(String path) {
        boolean centered = plugin.getConfig().getBoolean("settings.center-screens", true);
        String value = raw(path);
        if (value.startsWith("<red>[EveryBan] нет сообщения")) {
            value = "";
        }
        return centered ? Text.stripIndent(value) : value;
    }

    public String setting(String path, String fallback) {
        return plugin.getConfig().getString(path, fallback);
    }

    public boolean setting(String path, boolean fallback) {
        return plugin.getConfig().getBoolean(path, fallback);
    }

    public Component get(String path, Object... placeholders) {
        return Text.render(raw(path), placeholders);
    }

    public Component render(String path, Map<String, String> placeholders) {
        return Text.render(raw(path), toArray(placeholders));
    }

    public Map<String, String> placeholders(Punishment punishment) {
        return placeholders(punishment, punishment.name());
    }

    public Map<String, String> placeholders(Punishment punishment, String displayName) {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("player", displayName == null ? punishment.name() : displayName);
        map.put("staff", punishment.staff());
        map.put("reason", punishment.reason());
        map.put("date", TimeUtil.formatDate(punishment.created(), dateFormat()));
        map.put("expires", punishment.permanent()
                ? "навсегда"
                : TimeUtil.formatDate(punishment.expires(), dateFormat()) + " (" + TimeUtil.humanize(punishment.remaining()) + ")");
        map.put("duration", punishment.permanent() ? "навсегда" : TimeUtil.humanize(punishment.duration()));
        map.put("remaining", TimeUtil.humanize(punishment.remaining()));
        map.put("server", setting("settings.server-name", "Minecraft"));
        map.put("type", typeName(punishment.type()));
        map.put("color", setting("messages.colors." + punishment.type().key(), "red"));
        return map;
    }

    public String typeName(PunishType type) {
        return setting("messages.types." + type.key(), type.name());
    }

    public String dateFormat() {
        return setting("settings.date-format", "dd.MM.yyyy HH:mm");
    }

    public Component banScreen(Punishment punishment, String displayName) {
        return Text.render(screen("messages.ban.screen"), toArray(placeholders(punishment, displayName)));
    }

    public Component kickScreen(Punishment punishment, String displayName) {
        return Text.render(screen("messages.kick.screen"), toArray(placeholders(punishment, displayName)));
    }

    public Component muteNotify(Punishment punishment) {
        return render("messages.mute.notify", placeholders(punishment));
    }

    public Component historyHeader(String playerName) {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("player", playerName);
        map.put("server", setting("settings.server-name", "Minecraft"));
        return render("messages.history.header", map);
    }

    public Component historyEntry(Punishment punishment, int index) {
        Map<String, String> map = placeholders(punishment);
        map.put("index", String.valueOf(index));
        return render("messages.history.entry", map);
    }

    public Component simple(String path, String playerName, String staff) {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("player", playerName);
        map.put("staff", staff);
        map.put("server", setting("settings.server-name", "Minecraft"));
        return render(path, map);
    }

    public static Object[] toArray(Map<String, String> map) {
        Object[] array = new Object[map.size() * 2];
        int index = 0;
        for (Map.Entry<String, String> entry : map.entrySet()) {
            array[index++] = entry.getKey();
            array[index++] = entry.getValue();
        }
        return array;
    }
}
