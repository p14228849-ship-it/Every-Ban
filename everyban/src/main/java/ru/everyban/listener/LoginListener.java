package ru.everyban.listener;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import ru.everyban.EveryBanPlugin;
import ru.everyban.compat.ExternalBans;
import ru.everyban.model.Punishment;

/** Отдаёт забаненному игроку красивый экран ещё до входа в мир. */
public final class LoginListener implements Listener {

    private final EveryBanPlugin plugin;
    private final ExternalBans external;

    public LoginListener(EveryBanPlugin plugin, ExternalBans external) {
        this.plugin = plugin;
        this.external = external;
    }

    /** Наши баны — первыми, чтобы никто не перебил экран. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onOwnBan(AsyncPlayerPreLoginEvent event) {
        Punishment ban = plugin.store().activeBan(event.getUniqueId());
        if (ban == null) {
            return;
        }
        event.disallow(
                AsyncPlayerPreLoginEvent.Result.KICK_BANNED,
                plugin.messages().banScreen(ban, event.getName())
        );
    }

    /** Чужие баны — последними, чтобы перерисовать чужое сообщение в наш шаблон. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onExternalBan(AsyncPlayerPreLoginEvent event) {
        if (event.getLoginResult() == AsyncPlayerPreLoginEvent.Result.ALLOWED) {
            return;
        }
        if (plugin.store().activeBan(event.getUniqueId()) != null) {
            return;
        }
        if (!external.enabled()) {
            return;
        }

        boolean banned = event.getLoginResult() == AsyncPlayerPreLoginEvent.Result.KICK_BANNED;
        boolean other = event.getLoginResult() == AsyncPlayerPreLoginEvent.Result.KICK_OTHER;
        if (banned && !external.restyle()) {
            return;
        }
        if (other && !external.restyleOther()) {
            return;
        }
        if (!banned && !other) {
            return;
        }

        Punishment punishment = external.externalBan(event.getUniqueId(), event.getName());
        if (punishment == null) {
            if (!banned) {
                return;
            }
            punishment = external.fromMessage(event.getUniqueId(), event.getName(), event.getKickMessage());
        }

        event.disallow(event.getLoginResult(), plugin.messages().banScreen(punishment, event.getName()));
    }
}
