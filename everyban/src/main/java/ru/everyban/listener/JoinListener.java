package ru.everyban.listener;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import ru.everyban.EveryBanPlugin;
import ru.everyban.model.Punishment;

/** Напоминает игроку про активный мут при входе. */
public final class JoinListener implements Listener {

    private final EveryBanPlugin plugin;

    public JoinListener(EveryBanPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Punishment mute = plugin.store().activeMute(event.getPlayer().getUniqueId());
        if (mute == null) {
            return;
        }
        event.getPlayer().sendMessage(plugin.messages().render("messages.mute.join-notify", plugin.messages().placeholders(mute)));
    }
}
