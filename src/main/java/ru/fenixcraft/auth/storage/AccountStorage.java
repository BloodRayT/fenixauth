package ru.fenixcraft.auth.storage;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import ru.fenixcraft.auth.FenixAuthMod;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

public class AccountStorage {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path DB_PATH = Path.of("config", "fenixauth", "accounts.json");

    private final Map<String, AccountData> accounts = new ConcurrentHashMap<>();

    public static class SavedLocation {
        public String dimension;
        public double x;
        public double y;
        public double z;
        public float yRot;
        public float xRot;
    }

    public static class AccountData {
        public String username;
        public String passwordHash;
        public String salt;
        public String registerIp;
        public long registerDate;
        public String lastIp;
        public Set<String> knownIps = new HashSet<>();
        public long lastLoginTime;
        public String totpSecret;
        public boolean totpEnabled;
        public SavedLocation quitLocation;
    }

    public synchronized void load() {
        try {
            Files.createDirectories(DB_PATH.getParent());
            if (!Files.exists(DB_PATH)) {
                save();
                return;
            }
            String json = Files.readString(DB_PATH);
            Type type = new TypeToken<Map<String, AccountData>>() {}.getType();
            Map<String, AccountData> loaded = GSON.fromJson(json, type);
            accounts.clear();
            if (loaded != null) {
                accounts.putAll(loaded);
            }
        } catch (IOException e) {
            FenixAuthMod.LOGGER.error("Failed to load accounts.json", e);
        }
    }

    public synchronized void save() {
        try {
            Files.createDirectories(DB_PATH.getParent());
            Files.writeString(DB_PATH, GSON.toJson(accounts));
        } catch (IOException e) {
            FenixAuthMod.LOGGER.error("Failed to save accounts.json", e);
        }
    }

    public AccountData get(String username) {
        return accounts.get(username.toLowerCase(Locale.ROOT));
    }

    public boolean isRegistered(String username) {
        return accounts.containsKey(username.toLowerCase(Locale.ROOT));
    }

    public void put(AccountData data) {
        accounts.put(data.username.toLowerCase(Locale.ROOT), data);
        save();
    }

    public boolean remove(String username) {
        boolean removed = accounts.remove(username.toLowerCase(Locale.ROOT)) != null;
        if (removed) save();
        return removed;
    }

    public List<AccountData> findByIp(String ip) {
        return accounts.values().stream()
                .filter(acc -> ip.equals(acc.lastIp)
                        || ip.equals(acc.registerIp)
                        || (acc.knownIps != null && acc.knownIps.contains(ip)))
                .collect(Collectors.toList());
    }

    public long countRegisteredByIp(String ip) {
        return accounts.values().stream()
                .filter(acc -> ip.equals(acc.registerIp)
                        || (acc.registerIp == null && ip.equals(acc.lastIp)))
                .count();
    }
}
