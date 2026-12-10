package ru.everyban.storage;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import ru.everyban.EveryBanPlugin;
import ru.everyban.model.PunishType;
import ru.everyban.model.Punishment;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Хранилище наказаний: память + punishments.yml рядом с config.yml.
 * Списки неизменяемы после публикации, поэтому читать можно из async-потоков.
 */
public final class PunishStore {

    private final EveryBanPlugin plugin;
    private final File file;
    private final Map<UUID, List<Punishment>> data = new ConcurrentHashMap<>();
    private final Object lock = new Object();

    public PunishStore(EveryBanPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "punishments.yml");
        load();
    }

    private void load() {
        if (!file.exists()) {
            return;
        }
        YamlConfiguration config = new YamlConfiguration();
        try {
            config.load(file);
        } catch (Exception ex) {
            plugin.getLogger().severe("Не удалось прочитать punishments.yml: " + ex.getMessage());
            return;
        }
        ConfigurationSection root = config.getConfigurationSection("punishments");
        if (root == null) {
            return;
        }
        for (String key : root.getKeys(false)) {
            UUID uuid;
            try {
                uuid = UUID.fromString(key);
            } catch (IllegalArgumentException ex) {
                continue;
            }
            List<?> raw = root.getList(key);
            if (raw == null) {
                continue;
            }
            List<Punishment> list = new ArrayList<>();
            for (Object entry : raw) {
                if (entry instanceof Map<?, ?> map) {
                    Punishment punishment = Punishment.deserialize(uuid, map);
                    if (punishment != null) {
                        list.add(punishment);
                    }
                }
            }
            if (!list.isEmpty()) {
                data.put(uuid, List.copyOf(list));
            }
        }
        plugin.getLogger().info("Загружено наказаний: " + data.values().stream().mapToInt(List::size).sum());
    }

    public void add(Punishment punishment) {
        synchronized (lock) {
            data.compute(punishment.uuid(), (key, old) -> {
                List<Punishment> list = old == null ? new ArrayList<>() : new ArrayList<>(old);
                list.add(punishment);
                return List.copyOf(list);
            });
            save();
        }
    }

    public Punishment active(PunishType type, UUID uuid) {
        List<Punishment> list = data.get(uuid);
        if (list == null) {
            return null;
        }
        for (int i = list.size() - 1; i >= 0; i--) {
            Punishment punishment = list.get(i);
            if (punishment.type() == type && punishment.active()) {
                return punishment;
            }
        }
        return null;
    }

    public Punishment activeBan(UUID uuid) {
        return active(PunishType.BAN, uuid);
    }

    public Punishment activeMute(UUID uuid) {
        return active(PunishType.MUTE, uuid);
    }

    /** Снимает активное наказание нужного типа. @return снятое наказание или null. */
    public Punishment removeActive(PunishType type, UUID uuid) {
        synchronized (lock) {
            List<Punishment> list = data.get(uuid);
            if (list == null) {
                return null;
            }
            for (int i = list.size() - 1; i >= 0; i--) {
                Punishment punishment = list.get(i);
                if (punishment.type() == type && punishment.active()) {
                    List<Punishment> updated = new ArrayList<>(list);
                    updated.remove(i);
                    if (updated.isEmpty()) {
                        data.remove(uuid);
                    } else {
                        data.put(uuid, List.copyOf(updated));
                    }
                    save();
                    return punishment;
                }
            }
            return null;
        }
    }

    public List<Punishment> history(UUID uuid) {        List<Punishment> list = data.get(uuid);
        if (list == null) {
            return List.of();
        }
        return list.stream()
                .sorted(Comparator.comparingLong(Punishment::created))
                .toList();
    }

    /** Все активные баны — нужны для синхронизации с ванильным бан-листом. */
    public List<Punishment> activeBans() {
        List<Punishment> result = new ArrayList<>();
        for (List<Punishment> list : data.values()) {
            for (Punishment punishment : list) {
                if (punishment.type() == PunishType.BAN && punishment.active()) {
                    result.add(punishment);
                }
            }
        }
        return result;
    }

    public UUID uuidByName(String name) {
        for (Map.Entry<UUID, List<Punishment>> entry : data.entrySet()) {
            for (Punishment punishment : entry.getValue()) {
                if (punishment.name().equalsIgnoreCase(name)) {
                    return entry.getKey();
                }
            }
        }
        return null;
    }

    public void save() {
        synchronized (lock) {
            YamlConfiguration config = new YamlConfiguration();
            for (Map.Entry<UUID, List<Punishment>> entry : data.entrySet()) {
                List<Map<String, Object>> serialized = new ArrayList<>();
                for (Punishment punishment : entry.getValue()) {
                    serialized.add(punishment.serialize());
                }
                config.set("punishments." + entry.getKey(), serialized);
            }
            try {
                config.save(file);
            } catch (IOException ex) {
                plugin.getLogger().severe("Не удалось сохранить punishments.yml: " + ex.getMessage());
            }
        }
    }
}
