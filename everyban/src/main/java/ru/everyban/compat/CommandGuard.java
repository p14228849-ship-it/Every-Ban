package ru.everyban.compat;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.server.ServerCommandEvent;
import ru.everyban.EveryBanPlugin;

import java.util.Locale;
import java.util.Set;

/**
 * Страховка для команд, которые другие плагины (AdvancedBan) уводят к себе,
 * даже если у EveryBan есть такая же команда: перехватываем строку до Bukkit
 * и сами вызываем наш обработчик через /everyban:everyban.
 */
public final class CommandGuard implements Listener {

    private static final String ROUTE = "everyban:everyban";
    private static final Set<String> GUARDED = Set.of("unmute");

    private final EveryBanPlugin plugin;

    public CommandGuard(EveryBanPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerCommand(PlayerCommandPreprocessEvent event) {
        if (event.isCancelled()) {
            return;
        }
        if (handle(event.getMessage(), event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onConsoleCommand(ServerCommandEvent event) {
        if (!(event.getSender() instanceof ConsoleCommandSender)) {
            return;
        }
        if (handle(event.getCommand(), event.getSender())) {
            event.setCancelled(true);
        }
    }

    private boolean handle(String raw, CommandSender sender) {
        if (raw == null || raw.isBlank() || !plugin.getConfig().getBoolean("settings.override-commands", true)) {
            return false;
        }
        String line = raw.startsWith("/") ? raw.substring(1) : raw;
        line = line.trim();
        if (line.isEmpty()) {
            return false;
        }

        int space = line.indexOf(' ');
        String head = (space < 0 ? line : line.substring(0, space)).toLowerCase(Locale.ROOT);
        // наш внутренний маршрут не перехватываем, чтобы не было рекурсии
        if (head.equals("everyban:everyban") || head.equals("px:everyban")
                || head.equals("everyban:px") || head.equals("px:px")) {
            return false;
        }
        String label = head.contains(":") ? head.substring(head.indexOf(':') + 1) : head;
        if (!GUARDED.contains(label)) {
            return false;
        }

        String rest = space < 0 ? "" : line.substring(space + 1).trim();
        String command = ROUTE + " unmute" + (rest.isEmpty() ? "" : " " + rest);
        Bukkit.dispatchCommand(sender, command);
        return true;
    }
}
