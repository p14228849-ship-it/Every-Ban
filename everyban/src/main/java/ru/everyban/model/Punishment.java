package ru.everyban.model;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Одно наказание. {@code expires == 0} — навсегда.
 */
public record Punishment(
        PunishType type,
        UUID uuid,
        String name,
        String staff,
        String reason,
        long created,
        long expires
) {

    public boolean permanent() {
        return expires <= 0L;
    }

    public boolean active() {
        return permanent() || expires > System.currentTimeMillis();
    }

    public long remaining() {
        return permanent() ? Long.MAX_VALUE : Math.max(0L, expires - System.currentTimeMillis());
    }

    public long duration() {
        return permanent() ? Long.MAX_VALUE : Math.max(0L, expires - created);
    }

    public Map<String, Object> serialize() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("type", type.name());
        map.put("name", name);
        map.put("staff", staff);
        map.put("reason", reason);
        map.put("created", created);
        map.put("expires", expires);
        return map;
    }

    public static Punishment deserialize(UUID uuid, Map<?, ?> map) {
        try {
            PunishType type = PunishType.valueOf(str(map, "type", "BAN"));
            String name = str(map, "name", "unknown");
            String staff = str(map, "staff", "CONSOLE");
            String reason = str(map, "reason", "—");
            long created = number(map.get("created"));
            long expires = number(map.get("expires"));
            return new Punishment(type, uuid, name, staff, reason, created, expires);
        } catch (Exception ex) {
            return null;
        }
    }

    private static String str(Map<?, ?> map, String key, String fallback) {
        Object value = map.get(key);
        return value == null ? fallback : String.valueOf(value);
    }

    private static long number(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        return value == null ? 0L : Long.parseLong(String.valueOf(value));
    }
}
