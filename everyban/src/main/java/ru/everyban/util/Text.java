package ru.everyban.util;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/**
 * Единая точка разбора текста: legacy-цвета (&amp;c, &amp;x&amp;R&amp;R&amp;G&amp;G&amp;B&amp;B)
 * и MiniMessage (&lt;red&gt;, &lt;gradient:...&gt;) в одном шаблоне.
 */
public final class Text {

    private static final MiniMessage MM = MiniMessage.builder().strict(false).build();
    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();

    private static final char[] CODES = {'0', '1', '2', '3', '4', '5', '6', '7', '8', '9', 'a', 'b', 'c', 'd', 'e', 'f'};
    private static final String[] HEX = {
            "#000000", "#0000AA", "#00AA00", "#00AAAA",
            "#AA0000", "#AA00AA", "#FFAA00", "#AAAAAA",
            "#555555", "#5555FF", "#55FF55", "#55FFFF",
            "#FF5555", "#FF55FF", "#FFFF55", "#FFFFFF"
    };
    private static final String RESET = "<reset>";

    private Text() {
    }

    /** Собирает компонент: конвертирует legacy → MiniMessage, подставляет плейсхолдеры, парсит. */
    public static Component render(String template, Object... placeholders) {
        if (template == null || template.isEmpty()) {
            return Component.empty();
        }
        String mini = legacyToMini(template);
        if (placeholders != null && placeholders.length > 0) {
            for (int i = 0; i + 1 < placeholders.length; i += 2) {
                String key = "{" + placeholders[i] + "}";
                String value = escape(String.valueOf(placeholders[i + 1]));
                mini = mini.replace(key, value);
            }
        }
        return deserialize(mini);
    }

    /** Разбор текста без подстановок. */
    public static Component parse(String template) {
        return render(template);
    }

    /** Убирает ведущие пробелы у каждой строки: экран кика игра центрирует сама. */
    public static String stripIndent(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        String[] lines = value.split("\n", -1);
        StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                out.append('\n');
            }
            out.append(lines[i].stripLeading());
        }
        return out.toString();
    }

    public static Component deserialize(String mini) {
        try {
            return MM.deserialize(mini);
        } catch (Exception ex) {
            return Component.text(mini);
        }
    }

    public static String plain(Component component) {
        return PLAIN.serialize(component);
    }

    /** Экранирует пользовательский текст, чтобы никто не вставил свои теги. */
    public static String escape(String value) {
        if (value == null) {
            return "";
        }
        try {
            return MM.escapeTags(value);
        } catch (Throwable ignored) {
            return value.replace("<", "\\<");
        }
    }

    /** Переводит legacy-коды (&amp;c, &amp;l, &amp;x&amp;F&amp;F...) в теги MiniMessage. */
    public static String legacyToMini(String input) {
        StringBuilder out = new StringBuilder(input.length() + 128);
        int length = input.length();

        for (int i = 0; i < length; i++) {
            char c = input.charAt(i);
            if (c != '&' || i + 1 >= length) {
                out.append(c);
                continue;
            }

            char next = Character.toLowerCase(input.charAt(i + 1));

            if (next == 'x' && i + 13 < length) {
                StringBuilder hex = new StringBuilder("#");
                boolean valid = true;
                for (int k = 0; k < 6; k++) {
                    if (input.charAt(i + 2 + k * 2) != '&') {
                        valid = false;
                        break;
                    }
                    hex.append(input.charAt(i + 3 + k * 2));
                }
                if (valid) {
                    out.append(RESET).append('<').append(hex).append('>');
                    i += 13;
                    continue;
                }
            }

            if (next == '#' && i + 8 < length) {
                String hex = input.substring(i + 2, i + 8);
                if (hex.matches("[0-9a-fA-F]{6}")) {
                    out.append(RESET).append("<#").append(hex).append('>');
                    i += 7;
                    continue;
                }
            }

            String tag = tagFor(next);
            if (tag == null) {
                out.append(c);
                continue;
            }

            if (tag.equals("reset")) {
                out.append(RESET);
            } else if (tag.startsWith("#")) {
                out.append(RESET).append('<').append(tag).append('>');
            } else {
                out.append('<').append(tag).append('>');
            }
            i++;
        }
        return out.toString();
    }

    private static String tagFor(char code) {
        for (int i = 0; i < CODES.length; i++) {
            if (CODES[i] == code) {
                return HEX[i];
            }
        }
        return switch (code) {
            case 'l' -> "bold";
            case 'o' -> "italic";
            case 'n' -> "underlined";
            case 'm' -> "strikethrough";
            case 'k' -> "obfuscated";
            case 'r' -> "reset";
            default -> null;
        };
    }
}
