package ru.everyban.command;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import ru.everyban.EveryBanPlugin;
import ru.everyban.compat.ExternalBans;
import ru.everyban.config.Messages;
import ru.everyban.model.PunishType;
import ru.everyban.model.Punishment;
import ru.everyban.storage.PunishStore;
import ru.everyban.util.TimeUtil;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public final class PunishCommand implements CommandExecutor, TabCompleter {

    private static final List<String> DURATIONS = List.of("10m", "30m", "1h", "6h", "1d", "7d", "30d", "perm");
    private static final List<String> ROOT_SUBCOMMANDS = List.of("ban", "mute", "kick", "unban", "unmute", "history", "config", "reload");

    /** Понятные имена переключателей для /everyban config. */
    private static final Map<String, String> TOGGLES = new LinkedHashMap<>();

    static {
        TOGGLES.put("banplugins", "settings.compatibility.enabled");
        TOGGLES.put("bunplugins", "settings.compatibility.enabled");
        TOGGLES.put("compat", "settings.compatibility.enabled");
        TOGGLES.put("mirror", "settings.compatibility.mirror-to-vanilla");
        TOGGLES.put("restyle", "settings.compatibility.restyle-external-bans");
        TOGGLES.put("restyle-other", "settings.compatibility.restyle-kick-other");
        TOGGLES.put("broadcast", "settings.broadcast-punishments");
        TOGGLES.put("kicks", "settings.broadcast-kicks");
        TOGGLES.put("protect-staff", "settings.protect-staff");
        TOGGLES.put("override-commands", "settings.override-commands");
        TOGGLES.put("commands", "settings.override-commands");
    }

    private final EveryBanPlugin plugin;
    private final Messages messages;
    private final PunishStore store;
    private final ExternalBans externalBans;

    public PunishCommand(EveryBanPlugin plugin, ExternalBans externalBans) {
        this.plugin = plugin;
        this.messages = plugin.messages();
        this.store = plugin.store();
        this.externalBans = externalBans;
    }

    private record Target(UUID uuid, String name, Player online, boolean protectedPlayer) {
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String name = command.getName().toLowerCase(Locale.ROOT);
        return switch (name) {
            case "ban", "tempban" -> punish(sender, args, PunishType.BAN);
            case "mute", "tempmute" -> punish(sender, args, PunishType.MUTE);
            case "kick" -> kick(sender, args);
            case "unban", "pardon" -> pardon(sender, args, PunishType.BAN);
            case "unmute" -> pardon(sender, args, PunishType.MUTE);
            case "history", "phistory" -> history(sender, args, 0);
            case "everyban", "px" -> admin(sender, args);
            default -> false;
        };
    }

    // ------------------------------------------------------------------
    //  /ban  /mute
    // ------------------------------------------------------------------

    private boolean punish(CommandSender sender, String[] args, PunishType type) {
        String permission = type == PunishType.BAN ? "everyban.ban" : "everyban.mute";
        String base = type.key();

        if (!sender.hasPermission(permission)) {
            send(sender, messages.get("messages.no-permission"));
            return true;
        }
        if (args.length == 0) {
            send(sender, messages.get("messages.usage." + base));
            return true;
        }

        Target target = resolve(args[0]);
        if (target == null) {
            send(sender, messages.get("messages.player-not-found", "player", args[0]));
            return true;
        }
        if (sender instanceof Player player && player.getUniqueId().equals(target.uuid())) {
            send(sender, messages.get("messages.self-punish"));
            return true;
        }
        if (messages.setting("settings.protect-staff", true) && target.protectedPlayer() && !(sender instanceof ConsoleCommandSender)) {
            send(sender, messages.get("messages.protected-player", "player", target.name()));
            return true;
        }

        long duration = TimeUtil.PERMANENT;
        int index = 1;
        if (args.length > 1 && TimeUtil.looksLikeDuration(args[1])) {
            try {
                duration = TimeUtil.parse(args[1]);
                index = 2;
            } catch (IllegalArgumentException ex) {
                send(sender, messages.get("messages.invalid-duration", "value", args[1]));
                return true;
            }
        }

        String reason = args.length > index
                ? String.join(" ", Arrays.copyOfRange(args, index, args.length))
                : messages.setting("settings.default-reason", "Причина не указана");
        if (reason.isBlank()) {
            reason = "Причина не указана";
        }

        Punishment existing = store.active(type, target.uuid());
        if (existing != null) {
            send(sender, messages.render("messages." + base + ".already", messages.placeholders(existing, target.name())));
            return true;
        }

        long now = System.currentTimeMillis();
        long expires = duration <= 0L ? TimeUtil.PERMANENT : now + duration;

        Punishment punishment = new Punishment(type, target.uuid(), target.name(), senderName(sender), reason, now, expires);
        store.add(punishment);

        if (type == PunishType.BAN) {
            externalBans.mirrorBan(punishment);
            if (target.online() != null) {
                target.online().kick(messages.banScreen(punishment, target.name()));
            }
            if (messages.setting("settings.broadcast-punishments", true)) {
                broadcast("messages.ban.broadcast", punishment);
            }
            send(sender, messages.render("messages.ban.success", messages.placeholders(punishment, target.name())));
        } else {
            if (target.online() != null) {
                target.online().sendMessage(messages.muteNotify(punishment));
            }
            if (messages.setting("settings.broadcast-punishments", true)) {
                broadcast("messages.mute.broadcast", punishment);
            }
            send(sender, messages.render("messages.mute.success", messages.placeholders(punishment, target.name())));
        }
        return true;
    }

    // ------------------------------------------------------------------
    //  /kick
    // ------------------------------------------------------------------

    private boolean kick(CommandSender sender, String[] args) {
        if (!sender.hasPermission("everyban.kick")) {
            send(sender, messages.get("messages.no-permission"));
            return true;
        }
        if (args.length == 0) {
            send(sender, messages.get("messages.usage.kick"));
            return true;
        }

        Target target = resolve(args[0]);
        if (target == null) {
            send(sender, messages.get("messages.player-not-found", "player", args[0]));
            return true;
        }
        if (target.online() == null) {
            send(sender, messages.get("messages.player-offline", "player", target.name()));
            return true;
        }
        if (sender instanceof Player player && player.getUniqueId().equals(target.uuid())) {
            send(sender, messages.get("messages.self-punish"));
            return true;
        }
        if (messages.setting("settings.protect-staff", true) && target.protectedPlayer() && !(sender instanceof ConsoleCommandSender)) {
            send(sender, messages.get("messages.protected-player", "player", target.name()));
            return true;
        }

        String reason = args.length > 1
                ? String.join(" ", Arrays.copyOfRange(args, 1, args.length))
                : messages.setting("settings.default-reason", "Причина не указана");

        Punishment punishment = new Punishment(
                PunishType.KICK, target.uuid(), target.name(), senderName(sender),
                reason, System.currentTimeMillis(), TimeUtil.PERMANENT
        );

        target.online().kick(messages.kickScreen(punishment, target.name()));

        if (messages.setting("settings.broadcast-kicks", true)) {
            broadcast("messages.kick.broadcast", punishment);
        }
        send(sender, messages.render("messages.kick.success", messages.placeholders(punishment, target.name())));
        return true;
    }

    // ------------------------------------------------------------------
    //  /unban  /unmute
    // ------------------------------------------------------------------

    private boolean pardon(CommandSender sender, String[] args, PunishType type) {
        String permission = type == PunishType.BAN ? "everyban.unban" : "everyban.unmute";
        String usage = type == PunishType.BAN ? "unban" : "unmute";
        String group = type == PunishType.BAN ? "messages.ban" : "messages.mute";

        if (!sender.hasPermission(permission)) {
            send(sender, messages.get("messages.no-permission"));
            return true;
        }
        if (args.length == 0) {
            send(sender, messages.get("messages.usage." + usage));
            return true;
        }

        String name = args[0];
        String reason = args.length > 1
                ? String.join(" ", Arrays.copyOfRange(args, 1, args.length))
                : messages.setting("settings.default-pardon-reason", "Причина не указана");
        UUID uuid = resolveUuid(name);
        if (uuid == null) {
            send(sender, messages.get("messages.player-not-found", "player", name));
            return true;
        }

        Punishment removed = store.removeActive(type, uuid);
        if (removed == null) {
            send(sender, messages.get(group + "." + usage + "-none", "player", name));
            return true;
        }
        if (type == PunishType.BAN) {
            externalBans.pardonMirrored(removed);
        }

        Map<String, String> placeholders = new LinkedHashMap<>();
        placeholders.put("player", removed.name());
        placeholders.put("staff", senderName(sender));
        placeholders.put("reason", reason);
        placeholders.put("server", messages.setting("settings.server-name", "Minecraft"));

        send(sender, messages.render(group + "." + usage + "-success", placeholders));
        if (messages.setting("settings.broadcast-punishments", true)) {
            Bukkit.getOnlinePlayers().forEach(player -> player.sendMessage(messages.render(group + "." + usage + "-broadcast", placeholders)));
            Bukkit.getConsoleSender().sendMessage(messages.render(group + "." + usage + "-broadcast", placeholders));
        }
        return true;
    }

    // ------------------------------------------------------------------
    //  /history
    // ------------------------------------------------------------------

    private boolean history(CommandSender sender, String[] args, int offset) {
        if (!sender.hasPermission("everyban.history")) {
            send(sender, messages.get("messages.no-permission"));
            return true;
        }
        if (args.length <= offset) {
            send(sender, messages.get("messages.usage.history"));
            return true;
        }

        String name = args[offset];
        UUID uuid = resolveUuid(name);
        List<Punishment> list = uuid == null ? List.of() : store.history(uuid);

        String display = uuid == null ? name : (list.isEmpty() ? name : list.get(list.size() - 1).name());
        send(sender, messages.historyHeader(display));

        if (list.isEmpty()) {
            send(sender, messages.simple("messages.history.empty", display, senderName(sender)));
            return true;
        }

        int index = 1;
        for (Punishment punishment : list) {
            send(sender, messages.historyEntry(punishment, index++));
        }
        return true;
    }

    // ------------------------------------------------------------------
    //  /everyban
    // ------------------------------------------------------------------

    private boolean admin(CommandSender sender, String[] args) {
        if (args.length == 0) {
            send(sender, messages.get("messages.admin.help"));
            return true;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        String[] rest = Arrays.copyOfRange(args, 1, args.length);

        return switch (sub) {
            case "reload" -> {
                if (!sender.hasPermission("everyban.reload")) {
                    send(sender, messages.get("messages.no-permission"));
                    yield true;
                }
                plugin.reload();
                send(sender, messages.get("messages.admin.reload"));
                for (String error : plugin.textErrors()) {
                    send(sender, Component.text("Тексты: " + error, NamedTextColor.RED));
                }
                yield true;
            }
            case "history" -> history(sender, args, 1);
            case "config" -> config(sender, rest);
            case "ban" -> punish(sender, rest, PunishType.BAN);
            case "mute" -> punish(sender, rest, PunishType.MUTE);
            case "kick" -> kick(sender, rest);
            case "unban" -> pardon(sender, rest, PunishType.BAN);
            case "unmute" -> pardon(sender, rest, PunishType.MUTE);
            default -> {
                send(sender, messages.get("messages.admin.help"));
                yield true;
            }
        };
    }

    // ------------------------------------------------------------------
    //  /everyban config
    // ------------------------------------------------------------------

    private boolean config(CommandSender sender, String[] args) {
        if (!sender.hasPermission("everyban.config")) {
            send(sender, messages.get("messages.no-permission"));
            return true;
        }
        if (args.length == 0) {
            send(sender, messages.get("messages.admin.config-header"));
            for (Map.Entry<String, String> entry : uniqueToggles().entrySet()) {
                boolean value = plugin.getConfig().getBoolean(entry.getValue());
                send(sender, messages.get("messages.admin.config-entry",
                        "key", entry.getKey(),
                        "path", entry.getValue(),
                        "value", String.valueOf(value)));
            }
            return true;
        }

        String key = args[0].toLowerCase(Locale.ROOT);
        String path = TOGGLES.get(key);
        if (path == null && key.contains(".") && key.startsWith("settings.")) {
            path = key;
        }
        if (path == null) {
            send(sender, messages.get("messages.admin.config-unknown",
                    "key", args[0],
                    "keys", String.join(", ", uniqueToggles().keySet())));
            return true;
        }

        if (args.length < 2) {
            boolean current = plugin.getConfig().getBoolean(path);
            send(sender, messages.get("messages.admin.config-value",
                    "key", key, "value", String.valueOf(current), "state", state(current)));
            return true;
        }

        Boolean value = parseBoolean(args[1]);
        if (value == null) {
            send(sender, messages.get("messages.admin.config-usage"));
            return true;
        }

        plugin.getConfig().set(path, value);
        plugin.saveConfig();
        plugin.reload();
        send(sender, messages.get("messages.admin.config-set",
                "key", key, "value", String.valueOf(value), "state", state(value)));
        return true;
    }

    /** Канонические имена переключателей: имя → путь в config.yml. */
    private Map<String, String> uniqueToggles() {
        Map<String, String> byPath = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : TOGGLES.entrySet()) {
            byPath.putIfAbsent(entry.getValue(), entry.getKey());
        }
        Map<String, String> result = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : byPath.entrySet()) {
            result.put(entry.getValue(), entry.getKey());
        }
        return result;
    }

    private static String state(boolean value) {
        return value ? "включено" : "выключено";
    }

    private static Boolean parseBoolean(String raw) {
        if (raw == null) {
            return null;
        }
        return switch (raw.toLowerCase(Locale.ROOT)) {
            case "true", "1", "on", "yes", "y", "да", "вкл", "включить" -> Boolean.TRUE;
            case "false", "0", "off", "no", "n", "нет", "выкл", "выключить" -> Boolean.FALSE;
            default -> null;
        };
    }

    // ------------------------------------------------------------------
    //  Утилиты
    // ------------------------------------------------------------------

    private Target resolve(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online == null) {
            for (Player player : Bukkit.getOnlinePlayers()) {
                if (player.getName().equalsIgnoreCase(name)) {
                    online = player;
                    break;
                }
            }
        }
        if (online != null) {
            return new Target(online.getUniqueId(), online.getName(), online, isProtected(online));
        }

        OfflinePlayer offline = Bukkit.getOfflinePlayerIfCached(name);
        if (offline == null) {
            UUID stored = store.uuidByName(name);
            if (stored != null) {
                offline = Bukkit.getOfflinePlayer(stored);
            }
        }
        if (offline == null) {
            return null;
        }
        String display = offline.getName() == null ? name : offline.getName();
        return new Target(offline.getUniqueId(), display, null, false);
    }

    private UUID resolveUuid(String name) {
        Target target = resolve(name);
        return target == null ? null : target.uuid();
    }

    private static boolean isProtected(Player player) {
        return player.isOp() || player.hasPermission("everyban.exempt");
    }

    private void broadcast(String path, Punishment punishment) {
        Map<String, String> placeholders = messages.placeholders(punishment);
        Component component = messages.render(path, placeholders);
        Bukkit.getOnlinePlayers().forEach(player -> player.sendMessage(component));
        Bukkit.getConsoleSender().sendMessage(component);
    }

    private static String senderName(CommandSender sender) {
        return sender instanceof Player player ? player.getName() : "CONSOLE";
    }

    private static void send(CommandSender sender, Component component) {
        sender.sendMessage(component);
    }

    // ------------------------------------------------------------------
    //  Автодополнение
    // ------------------------------------------------------------------

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        String name = command.getName().toLowerCase(Locale.ROOT);

        if (name.equals("everyban") || name.equals("px")) {
            if (args.length == 1) {
                return filter(ROOT_SUBCOMMANDS, args[0]);
            }
            String sub = args[0].toLowerCase(Locale.ROOT);
            if (sub.equals("config")) {
                if (args.length == 2) {
                    return filter(new ArrayList<>(uniqueToggles().keySet()), args[1]);
                }
                if (args.length == 3) {
                    return filter(List.of("true", "false"), args[2]);
                }
                return List.of();
            }
            if (args.length == 2 && !sub.equals("reload")) {
                return filter(onlineNames(), args[1]);
            }
            if (args.length == 3 && (sub.equals("ban") || sub.equals("mute"))) {
                return filter(DURATIONS, args[2]);
            }
            return List.of();
        }

        if (args.length == 1) {
            return filter(onlineNames(), args[0]);
        }
        if (args.length == 2 && (name.equals("ban") || name.equals("tempban") || name.equals("mute") || name.equals("tempmute"))) {
            return filter(DURATIONS, args[1]);
        }
        return List.of();
    }

    private static List<String> onlineNames() {
        List<String> names = new ArrayList<>();
        Bukkit.getOnlinePlayers().forEach(player -> names.add(player.getName()));
        return names;
    }

    private static List<String> filter(List<String> source, String prefix) {
        String lower = prefix == null ? "" : prefix.toLowerCase(Locale.ROOT);
        List<String> result = new ArrayList<>();
        for (String value : source) {
            if (value.toLowerCase(Locale.ROOT).startsWith(lower)) {
                result.add(value);
            }
        }
        return result;
    }
}
