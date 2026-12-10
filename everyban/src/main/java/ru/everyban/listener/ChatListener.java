package ru.everyban.listener;

import io.papermc.paper.event.player.AsyncChatEvent;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import ru.everyban.EveryBanPlugin;
import ru.everyban.model.Punishment;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Блокирует чат и личные сообщения для игроков под мьютом. */
public final class ChatListener implements Listener {

    private final EveryBanPlugin plugin;

    public ChatListener(EveryBanPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncChatEvent event) {
        Player player = event.getPlayer();
        if (player.hasPermission("everyban.mute.bypass")) {
            return;
        }
        Punishment mute = plugin.store().activeMute(player.getUniqueId());
        if (mute == null) {
            return;
        }
        event.setCancelled(true);
        player.sendMessage(plugin.messages().render("messages.mute.chat-blocked", plugin.messages().placeholders(mute)));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        Player player = event.getPlayer();
        if (player.hasPermission("everyban.mute.bypass")) {
            return;
        }
        Punishment mute = plugin.store().activeMute(player.getUniqueId());
        if (mute == null) {
            return;
        }

        String root = commandRoot(event.getMessage());
        if (root.isEmpty() || !blockedCommands().contains(root)) {
            return;
        }

        event.setCancelled(true);
        Map<String, String> placeholders = plugin.messages().placeholders(mute);
        placeholders.put("command", root);
        player.sendMessage(plugin.messages().render("messages.mute.command-blocked", placeholders));
    }

    private Set<String> blockedCommands() {
        List<String> list = plugin.getConfig().getStringList("settings.mute-blocked-commands");
        Set<String> set = new HashSet<>();
        for (String value : list) {
            if (value != null && !value.isBlank()) {
                set.add(value.toLowerCase(Locale.ROOT));
            }
        }
        return set;
    }

    private static String commandRoot(String message) {
        if (message == null || message.isEmpty()) {
            return "";
        }
        String withoutSlash = message.startsWith("/") ? message.substring(1) : message;
        int space = withoutSlash.indexOf(' ');
        String root = (space < 0 ? withoutSlash : withoutSlash.substring(0, space)).toLowerCase(Locale.ROOT);
        int colon = root.indexOf(':');
        if (colon >= 0) {
            root = root.substring(colon + 1);
        }
        return root;
    }
}
