package ru.everyban.config;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import ru.everyban.EveryBanPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Отдельные файлы с текстами: messages/ban.yml, kick.yml, mute.yml, unban.yml, unmute.yml.
 * Значения из них перекрывают config.yml, поэтому текст можно править, не трогая декор.
 *
 * <p>Файлы пишутся вручную: строка вида {@code - &x&0&0&0&0&0&0&l-...} для YAML — это
 * начало якоря, поэтому стандартная сериализация Bukkit ломала файл, и плагин не мог
 * прочитать его обратно. Значения всегда берутся в одинарные кавычки (или блок),
 * а старые сломанные файлы автоматически подлатываются при чтении.</p>
 */
public final class MessageFiles {

    private record Group(String file, String section, String prefix) {
    }

    /** Результат чтения: перекрытия и список проблемных файлов. */
    public record Result(Map<String, Object> overlay, List<String> errors) {
    }

    private static final List<Group> GROUPS = List.of(
            new Group("ban.yml", "messages.ban", ""),
            new Group("kick.yml", "messages.kick", ""),
            new Group("mute.yml", "messages.mute", ""),
            new Group("unban.yml", "messages.ban", "unban-"),
            new Group("unmute.yml", "messages.mute", "unmute-")
    );

    private static final List<String> HEADER = List.of(
            "Текст для {file} — правьте только слова.",
            "Цвета, градиенты и разделители <...> лучше оставить как есть.",
            "Плейсхолдеры: {player} {staff} {reason} {expires} {duration} {remaining} {server} {type}",
            "Строки с символами & * ! % @ ` должны оставаться в кавычках - иначе YAML не прочитается."
    );

    /** Символы, с которых YAML начинает служебную конструкцию (якорь, ссылка, тег и т.п.). */
    private static final String SPECIAL = "&*!%@`";

    private MessageFiles() {
    }

    /** Создаёт файлы с текущими текстами, если их ещё нет. */
    public static void ensureDefaults(EveryBanPlugin plugin) {
        File dir = new File(plugin.getDataFolder(), "messages");
        if (!dir.exists() && !dir.mkdirs()) {
            return;
        }
        YamlConfiguration defaults;
        try (InputStream stream = plugin.getResource("config.yml")) {
            if (stream == null) {
                return;
            }
            defaults = YamlConfiguration.loadConfiguration(new InputStreamReader(stream, StandardCharsets.UTF_8));
        } catch (Exception ex) {
            plugin.getLogger().warning("Не удалось прочитать встроенные тексты: " + ex.getMessage());
            return;
        }

        for (Group group : GROUPS) {
            File file = new File(dir, group.file());
            if (file.exists()) {
                continue;
            }
            ConfigurationSection section = defaults.getConfigurationSection(group.section());
            if (section == null) {
                continue;
            }
            Map<String, Object> values = new LinkedHashMap<>();
            for (String key : section.getKeys(false)) {
                if (group.prefix().isEmpty()) {
                    if (key.startsWith("unban-") || key.startsWith("unmute-")) {
                        continue;
                    }
                    values.put(key, section.get(key));
                } else if (key.startsWith(group.prefix())) {
                    values.put(key.substring(group.prefix().length()), section.get(key));
                }
            }
            try {
                write(file, values);
            } catch (IOException ex) {
                plugin.getLogger().warning("Не удалось создать " + file.getName() + ": " + ex.getMessage());
            }
        }
    }

    /** Читает файлы и возвращает карту «полный путь → значение». */
    public static Result load(EveryBanPlugin plugin) {
        Map<String, Object> overlay = new LinkedHashMap<>();
        List<String> errors = new ArrayList<>();
        File dir = new File(plugin.getDataFolder(), "messages");
        if (!dir.isDirectory()) {
            return new Result(overlay, errors);
        }
        for (Group group : GROUPS) {
            File file = new File(dir, group.file());
            if (!file.isFile()) {
                continue;
            }
            YamlConfiguration config = read(plugin, file, errors);
            if (config == null) {
                continue;
            }
            for (String key : config.getKeys(false)) {
                overlay.put(group.section() + "." + group.prefix() + key, config.get(key));
            }
        }
        return new Result(overlay, errors);
    }

    /** Читает один файл; при поломке YAML пробует починить его и прочитать снова. */
    private static YamlConfiguration read(EveryBanPlugin plugin, File file, List<String> errors) {
        try {
            YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
            if (!config.getKeys(false).isEmpty()) {
                return config;
            }
            errors.add(file.getName() + ": файл пустой или не разобрался");
            return null;
        } catch (RuntimeException ex) {
            String reason = firstLine(ex);
            plugin.getLogger().warning(file.getName() + ": " + reason + " — пробую подлатать файл.");
            if (!repair(file)) {
                errors.add(file.getName() + ": " + reason + " — текст не применён, правьте файл");
                return null;
            }
            try {
                YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
                if (config.getKeys(false).isEmpty()) {
                    errors.add(file.getName() + ": файл пустой или не разобрался");
                    return null;
                }
                plugin.getLogger().info(file.getName() + ": кавычки восстановлены, текст перечитан.");
                return config;
            } catch (RuntimeException again) {
                errors.add(file.getName() + ": " + firstLine(again) + " — текст не применён");
                return null;
            }
        }
    }

    private static String firstLine(Throwable ex) {
        String message = ex.getMessage();
        if (message == null || message.isBlank()) {
            return ex.getClass().getSimpleName();
        }
        int cut = message.indexOf('\n');
        return (cut > 0 ? message.substring(0, cut) : message).trim();
    }

    /**
     * Подлатывает старые файлы: строки, которые начинаются со служебного символа YAML
     * (&amp;x&amp;0&amp;0...) и не взяты в кавычки, оборачивает в одинарные кавычки.
     *
     * @return true, если файл изменился
     */
    private static boolean repair(File file) {
        Path path = file.toPath();
        List<String> lines;
        try {
            lines = Files.readAllLines(path, StandardCharsets.UTF_8);
        } catch (IOException ex) {
            return false;
        }
        boolean changed = false;
        List<String> out = new ArrayList<>(lines.size());
        for (String line : lines) {
            String fixed = quoteSpecial(line);
            changed |= !fixed.equals(line);
            out.add(fixed);
        }
        if (!changed) {
            return false;
        }
        try {
            Files.write(path, String.join("\n", out).concat("\n").getBytes(StandardCharsets.UTF_8));
            return true;
        } catch (IOException ex) {
            return false;
        }
    }

    /** Если значение после «- » или «ключ: » начинается со служебного символа — берём в кавычки. */
    private static String quoteSpecial(String line) {
        String trimmed = line.stripLeading();
        if (trimmed.isEmpty() || trimmed.startsWith("#")) {
            return line;
        }
        int indent = line.length() - trimmed.length();
        int offset;
        String value;
        if (trimmed.startsWith("- ")) {
            offset = indent + 2;
            value = trimmed.substring(2);
        } else {
            int colon = trimmed.indexOf(": ");
            if (colon < 0) {
                return line;
            }
            offset = indent + colon + 2;
            value = trimmed.substring(colon + 2);
        }
        if (value.isEmpty() || !SPECIAL.contains(value.substring(0, 1))) {
            return line;
        }
        if (value.length() > 1 && (value.endsWith("'") || value.endsWith("\""))) {
            return line;
        }
        String quoted = "'" + value.replace("'", "''") + "'";
        return line.substring(0, offset) + quoted;
    }

    /** Пишет файл вручную, чтобы значения с &amp; и &lt; всегда читались обратно. */
    private static void write(File file, Map<String, Object> values) throws IOException {
        StringBuilder out = new StringBuilder();
        for (String line : HEADER) {
            out.append("# ").append(line.replace("{file}", file.getName())).append('\n');
        }
        out.append('\n');

        for (Map.Entry<String, Object> entry : values.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            if (value instanceof List<?> list) {
                out.append(key).append(":\n");
                for (Object item : list) {
                    appendBlock(out, "- ", String.valueOf(item == null ? "" : item));
                }
            } else {
                appendBlock(out, key + ": ", String.valueOf(value == null ? "" : value));
            }
        }
        Files.write(file.toPath(), out.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static void appendBlock(StringBuilder out, String prefix, String value) {
        if (!value.contains("\n")) {
            out.append(prefix).append('\'').append(value.replace("'", "''")).append("'\n");
            return;
        }
        out.append(prefix).append("|-\n");
        for (String line : value.split("\n", -1)) {
            if (line.isEmpty()) {
                out.append('\n');
            } else {
                out.append("  ").append(line).append('\n');
            }
        }
    }
}
