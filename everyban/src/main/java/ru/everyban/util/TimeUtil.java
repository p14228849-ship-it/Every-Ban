package ru.everyban.util;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Сроки: парсинг "1d12h30m", "7d", "perm" и человекочитаемый вывод. */
public final class TimeUtil {

    public static final long PERMANENT = 0L;

    private static final Pattern PART = Pattern.compile("(?i)(\\d+)(mo|[smhdwy])");
    private static final Set<String> PERMANENT_WORDS = Set.of(
            "perm", "permanent", "forever", "inf", "infinity", "never", "навсегда", "0", "-1", "∞"
    );

    private TimeUtil() {
    }

    public static boolean isPermanent(String value) {
        return value != null && PERMANENT_WORDS.contains(value.trim().toLowerCase(Locale.ROOT));
    }

    /** Похоже ли значение на срок, а не на причину. */
    public static boolean looksLikeDuration(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        String v = value.trim().toLowerCase(Locale.ROOT);
        if (PERMANENT_WORDS.contains(v)) {
            return true;
        }
        if (!v.matches("\\d.*")) {
            return false;
        }
        return PART.matcher(v).replaceAll("").isEmpty();
    }

    /** @return длительность в миллисекундах, 0 — навсегда. */
    public static long parse(String value) {
        String v = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        if (PERMANENT_WORDS.contains(v)) {
            return PERMANENT;
        }
        Matcher m = PART.matcher(v);
        long total = 0L;
        int matches = 0;
        while (m.find()) {
            long amount = Long.parseLong(m.group(1));
            total += unitMillis(m.group(2)) * amount;
            matches++;
        }
        if (matches == 0 || !PART.matcher(v).replaceAll("").isEmpty()) {
            throw new IllegalArgumentException("Неверный срок: " + value);
        }
        return total;
    }

    private static long unitMillis(String unit) {
        return switch (unit.toLowerCase(Locale.ROOT)) {
            case "s" -> 1_000L;
            case "m" -> 60_000L;
            case "h" -> 3_600_000L;
            case "d" -> 86_400_000L;
            case "w" -> 604_800_000L;
            case "mo" -> 2_592_000_000L;
            case "y" -> 31_536_000_000L;
            default -> throw new IllegalArgumentException("Неизвестная единица: " + unit);
        };
    }

    /** "2д 5ч 13мин" или "навсегда". */
    public static String humanize(long millis) {
        if (millis <= 0) {
            return "навсегда";
        }
        long seconds = millis / 1000L;
        long days = seconds / 86_400L;
        seconds %= 86_400L;
        long hours = seconds / 3_600L;
        seconds %= 3_600L;
        long minutes = seconds / 60L;
        seconds %= 60L;

        StringBuilder sb = new StringBuilder();
        if (days > 0) {
            sb.append(days).append("д ");
        }
        if (hours > 0) {
            sb.append(hours).append("ч ");
        }
        if (minutes > 0) {
            sb.append(minutes).append("мин ");
        }
        if (seconds > 0 && days == 0) {
            sb.append(seconds).append("с");
        }
        if (sb.isEmpty()) {
            sb.append("меньше секунды");
        }
        return sb.toString().trim();
    }

    public static String formatDate(long epochMillis, String pattern) {
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern(pattern, Locale.forLanguageTag("ru"))
                .withZone(ZoneId.systemDefault());
        return formatter.format(Instant.ofEpochMilli(epochMillis));
    }
}
