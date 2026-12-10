package ru.everyban.compat;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.command.PluginCommand;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredListener;
import ru.everyban.EveryBanPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Забирает базовые подписи команд (/mute, /unmute, /ban, /kick…) у других плагинов
 * (AdvancedBan, EssentialsX, LiteBans и т.п.), иначе их английские ответы
 * перебивают наши, а /unmute вообще уходит «не туда».
 */
public final class CommandOverrides {

    private static final List<String> LABELS = List.of(
            "ban", "tempban", "mute", "tempmute", "kick",
            "unban", "pardon", "unmute",
            "history", "phistory", "everyban", "px"
    );

    private CommandOverrides() {
    }

    public static void apply(EveryBanPlugin plugin) {
        if (!plugin.getConfig().getBoolean("settings.override-commands", true)) {
            return;
        }
        silenceCommandInterceptors(plugin);
        CommandMap map;
        try {
            map = Bukkit.getCommandMap();
        } catch (Throwable ignored) {
            return;
        }
        Map<String, Command> known = map.getKnownCommands();
        for (String label : LABELS) {
            PluginCommand ours = plugin.getCommand(label);
            if (ours == null) {
                continue;
            }
            Command current = known.get(label);
            if (current == ours) {
                known.putIfAbsent("everyban:" + label, ours);
                continue;
            }
            if (current != null) {
                Plugin owner = current instanceof PluginCommand pluginCommand
                        ? pluginCommand.getPlugin()
                        : null;
                String ownerName = owner == null ? "другой плагин" : owner.getName();
                if (owner == plugin) {
                    continue;
                }
                plugin.getLogger().info("Команда /" + label + " забрана у " + ownerName
                        + " (вернуть: /everyban config override-commands false).");
            }
            known.put(label, ours);
            known.putIfAbsent("everyban:" + label, ours);
        }
    }

    /**
     * AdvancedBan и подобные ловят команды в PlayerCommandPreprocessEvent и отменяют их
     * ещё до Bukkit CommandMap — из-за этого даже /everyban:unmute уходил к ним.
     * Снимаем такие слушатели (только у известных «перехватчиков»).
     */
    private static void silenceCommandInterceptors(EveryBanPlugin plugin) {
        HandlerList handlers;
        RegisteredListener[] listeners;
        try {
            handlers = PlayerCommandPreprocessEvent.getHandlerList();
            listeners = handlers.getRegisteredListeners();
        } catch (Throwable ignored) {
            return;
        }
        List<RegisteredListener> drop = new ArrayList<>();
        for (RegisteredListener registered : listeners) {
            if (registered.getPlugin() == plugin) {
                continue;
            }
            String name = registered.getListener().getClass().getName();
            if (name.startsWith("me.leoko.advancedban.") || name.startsWith("com.leoko.advancedban.")) {
                drop.add(registered);
            }
        }
        for (RegisteredListener registered : drop) {
            try {
                handlers.unregister(registered);
                plugin.getLogger().info("Отключён перехват команд " + registered.getPlugin().getName()
                        + " (" + registered.getListener().getClass().getSimpleName() + ").");
            } catch (Throwable ignored) {
            }
        }
    }
}
