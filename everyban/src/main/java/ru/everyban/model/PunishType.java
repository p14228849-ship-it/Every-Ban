package ru.everyban.model;

import java.util.Locale;

public enum PunishType {
    BAN,
    MUTE,
    KICK;

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }
}
