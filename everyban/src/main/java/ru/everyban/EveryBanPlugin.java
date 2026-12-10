package ru.everyban;

import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import ru.everyban.command.PunishCommand;
import ru.everyban.compat.CommandGuard;
import ru.everyban.compat.CommandOverrides;
import ru.everyban.compat.ExternalBans;
import ru.everyban.config.MessageFiles;
import ru.everyban.config.Messages;
import ru.everyban.listener.ChatListener;
import ru.everyban.listener.JoinListener;
import ru.everyban.listener.LoginListener;
import ru.everyban.storage.PunishStore;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

public final class EveryBanPlugin extends JavaPlugin {

    private static final String[] LABELS = {
            "ban", "tempban", "mute", "tempmute", "kick",
            "unban", "pardon", "unmute",
            "history", "phistory",
            "everyban", "px"
    };

    private Messages messages;
    private PunishStore store;
    private ExternalBans externalBans;
    private List<String> textErrors = List.of();

    @Override
    public void onEnable() {
        migrateLegacyData();
        saveDefaultConfig();
        mergeDefaults();
        MessageFiles.ensureDefaults(this);
        this.messages = new Messages(this);
        applyTextFiles();
        this.store = new PunishStore(this);
        this.externalBans = new ExternalBans(this);
        this.externalBans.cleanupMirrored();

        PunishCommand command = new PunishCommand(this, externalBans);
        for (String label : LABELS) {
            PluginCommand pluginCommand = getCommand(label);
            if (pluginCommand == null) {
                continue;
            }
            pluginCommand.setExecutor(command);
            pluginCommand.setTabCompleter(command);
        }

        Bukkit.getPluginManager().registerEvents(new LoginListener(this, externalBans), this);
        Bukkit.getPluginManager().registerEvents(new ChatListener(this), this);
        Bukkit.getPluginManager().registerEvents(new JoinListener(this), this);
        Bukkit.getPluginManager().registerEvents(new CommandGuard(this), this);

        // Другие плагины (AdvancedBan и т.п.) могли зарегистрировать те же команды
        // позже нас — забираем подписи после того, как включатся все плагины.
        Bukkit.getScheduler().runTask(this, () -> CommandOverrides.apply(this));

        getLogger().info("EveryBan включён — баны, кики и мьюты с hex-градиентами.");
    }

    @Override
    public void onDisable() {
        if (store != null) {
            store.save();
        }
    }

    /** Переносит данные из plugins/PunishX в plugins/EveryBan при первом запуске. */
    private void migrateLegacyData() {
        File newDir = getDataFolder();
        File oldDir = new File(newDir.getParentFile(), "PunishX");
        if (!oldDir.isDirectory() || new File(newDir, "config.yml").isFile()) {
            return;
        }
        if (!newDir.exists() && !newDir.mkdirs()) {
            return;
        }
        int copied = 0;
        try {
            Path source = oldDir.toPath();
            Path target = newDir.toPath();
            try (Stream<Path> files = Files.walk(source)) {
                for (Path path : files.toList()) {
                    Path relative = source.relativize(path);
                    Path destination = target.resolve(relative);
                    if (Files.isDirectory(path)) {
                        Files.createDirectories(destination);
                        continue;
                    }
                    if (Files.exists(destination)) {
                        continue;
                    }
                    Files.createDirectories(destination.getParent());
                    Files.copy(path, destination);
                    copied++;
                }
            }
            getLogger().info("Данные перенесены из plugins/PunishX: файлов " + copied + ".");
        } catch (Exception ex) {
            getLogger().warning("Не удалось перенести данные из PunishX: " + ex.getMessage());
        }
    }

    /** Докидывает в старый config.yml новые ключи, чтобы обновление не ломало сообщения. */
    private void mergeDefaults() {
        int current = 6;
        int stored = getConfig().getInt("settings.config-version", 1);
        if (stored >= current) {
            return;
        }
        try (InputStream stream = getResource("config.yml")) {
            if (stream != null) {
                YamlConfiguration defaults = YamlConfiguration.loadConfiguration(
                        new InputStreamReader(stream, StandardCharsets.UTF_8));
                getConfig().setDefaults(defaults);
                getConfig().options().copyDefaults(true);
            }
            if (stored < 4) {
                // ванильный бан-лист проверяется раньше плагинов и перебивал наш экран
                getConfig().set("settings.compatibility.mirror-to-vanilla", false);
            }
            getConfig().set("settings.config-version", current);
            saveConfig();
            reloadConfig();
            getLogger().info("Конфигурация обновлена до версии " + current + ".");
        } catch (Exception ex) {
            getLogger().warning("Не удалось обновить config.yml: " + ex.getMessage());
        }
    }

    public Messages messages() {
        return messages;
    }    public PunishStore store() {
        return store;
    }

    public ExternalBans externalBans() {
        return externalBans;
    }

    /** Перечитывает config.yml и messages/*.yml. */
    public void reload() {
        reloadConfig();
        MessageFiles.ensureDefaults(this);
        applyTextFiles();
    }

    /** Проблемные файлы текстов после последнего чтения (пусто, если всё применилось). */
    public List<String> textErrors() {
        return textErrors;
    }

    private void applyTextFiles() {
        MessageFiles.Result result = MessageFiles.load(this);
        messages.setOverlay(result.overlay());
        this.textErrors = result.errors();
        for (String error : result.errors()) {
            getLogger().warning("Тексты: " + error);
        }
    }
}
