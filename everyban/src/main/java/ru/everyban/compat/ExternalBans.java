package ru.everyban.compat;

import org.bukkit.BanEntry;
import org.bukkit.BanList;
import org.bukkit.Bukkit;
import ru.everyban.EveryBanPlugin;
import ru.everyban.model.PunishType;
import ru.everyban.model.Punishment;

import java.util.Date;
import java.util.UUID;

/**
 * Совместимость с другими плагинами банов и ванильным /ban.
 * <ul>
 *   <li>читает чужой бан из ванильного списка и отдаёт его в наш экран;</li>
 *   <li>дублирует наши баны в ванильный список, чтобы их видели другие плагины.</li>
 * </ul>
 */
public final class ExternalBans {

    private static final String BASE = "settings.compatibility.";

    private final EveryBanPlugin plugin;

    public ExternalBans(EveryBanPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean enabled() {
        return plugin.getConfig().getBoolean(BASE + "enabled", true);
    }

    public boolean restyle() {
        return enabled() && plugin.getConfig().getBoolean(BASE + "restyle-external-bans", true);
    }

    public boolean restyleOther() {
        return restyle() && plugin.getConfig().getBoolean(BASE + "restyle-kick-other", false);
    }

    public boolean mirror() {
        return enabled() && plugin.getConfig().getBoolean(BASE + "mirror-to-vanilla", true);
    }

    private BanList<?> banList() {
        return Bukkit.getBanList(BanList.Type.NAME);
    }

    /** Дублирует наш бан в ванильный список — его увидят другие плагины и /banlist. */
    public void mirrorBan(Punishment punishment) {
        if (!mirror()) {
            return;
        }
        try {
            Date expires = punishment.permanent() ? null : new Date(punishment.expires());
            banList().addBan(punishment.name(), punishment.reason(), expires, punishment.staff());
        } catch (Exception ex) {
            plugin.getLogger().warning("Не удалось продублировать бан в ванильный список: " + ex.getMessage());
        }
    }

    public void mirrorPardon(String name) {
        if (!mirror()) {
            return;
        }
        try {
            BanList<?> list = banList();
            if (list.isBanned(name)) {
                list.pardon(name);
            }
        } catch (Exception ignored) {
        }
    }

    /**
     * Снимает с ванильного бан-листа запись, которую раньше поставил сам EveryBan.
     * Нужно и при выключенном зеркалировании: старые дубликаты перебивают наш экран.
     */
    public void pardonMirrored(Punishment punishment) {
        try {
            BanList<?> list = banList();
            if (!list.isBanned(punishment.name())) {
                return;
            }
            BanEntry<?> entry = list.getBanEntry(punishment.name());
            if (mirror() || isOurs(entry, punishment)) {
                list.pardon(punishment.name());
            }
        } catch (Exception ignored) {
        }
    }

    /** При старте убирает дубликаты наших банов из banned-players.json. */
    public void cleanupMirrored() {
        if (mirror()) {
            return;
        }
        int removed = 0;
        for (Punishment punishment : plugin.store().activeBans()) {
            try {
                BanList<?> list = banList();
                if (!list.isBanned(punishment.name())) {
                    continue;
                }
                BanEntry<?> entry = list.getBanEntry(punishment.name());
                if (isOurs(entry, punishment)) {
                    list.pardon(punishment.name());
                    removed++;
                }
            } catch (Exception ignored) {
            }
        }
        if (removed > 0) {
            plugin.getLogger().info("Убрано дубликатов ванильного бана: " + removed + " (экран покажет EveryBan).");
        }
    }

    private static boolean isOurs(BanEntry<?> entry, Punishment punishment) {
        if (entry == null) {
            return false;
        }
        String reason = entry.getReason();
        String source = entry.getSource();
        boolean sameReason = reason != null && reason.equals(punishment.reason());
        boolean sameStaff = source != null && source.equalsIgnoreCase(punishment.staff());
        return sameReason && sameStaff;
    }

    /** Бан, выставленный не EveryBan: ванильный /ban или другой плагин через бан-лист. */
    public Punishment externalBan(UUID uuid, String name) {
        try {
            BanList<?> list = banList();
            if (!list.isBanned(name)) {
                return null;
            }
            BanEntry<?> entry = list.getBanEntry(name);
            String reason = entry == null || entry.getReason() == null || entry.getReason().isBlank()
                    ? plugin.messages().setting("settings.default-reason", "Причина не указана")
                    : entry.getReason();
            String staff = entry == null || entry.getSource() == null || entry.getSource().isBlank()
                    ? "Другой плагин"
                    : entry.getSource();
            long expires = entry == null || entry.getExpiration() == null ? 0L : entry.getExpiration().getTime();
            return new Punishment(PunishType.BAN, uuid, name, staff, reason, System.currentTimeMillis(), expires);
        } catch (Exception ex) {
            return null;
        }
    }

    /** Бан, о котором знает только чужой плагин: собираем наказание из его сообщения. */
    public Punishment fromMessage(UUID uuid, String name, String rawMessage) {
        String reason = "Причина не указана";
        if (rawMessage != null && !rawMessage.isBlank()) {
            String plain = ru.everyban.util.Text.plain(ru.everyban.util.Text.parse(rawMessage)).trim();
            if (!plain.isEmpty()) {
                reason = plain;
            }
        }
        return new Punishment(PunishType.BAN, uuid, name, "Другой плагин", reason, System.currentTimeMillis(), 0L);
    }
}
