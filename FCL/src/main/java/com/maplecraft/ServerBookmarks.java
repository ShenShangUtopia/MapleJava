package com.maplecraft;

import android.content.SharedPreferences;
import org.json.*;
import java.util.*;

public final class ServerBookmarks {
    static final int LIMIT = 12;
    public static final class Entry {
        public final String name, address;
        private final ServerAddress endpoint;
        final String shortcutId;
        Entry(String name, ServerAddress endpoint) {
            this(name, endpoint, null);
        }
        private Entry(String name, ServerAddress endpoint, String shortcutId) {
            this.name = name;
            this.endpoint = endpoint;
            this.address = endpoint.inputString();
            this.shortcutId = shortcutId;
        }
        boolean matches(ServerAddress candidate) { return endpoint.equals(candidate); }
        boolean matchesSearch(String query) {
            String needle = query.trim().toLowerCase(Locale.ROOT);
            return name.toLowerCase(Locale.ROOT).contains(needle) || address.toLowerCase(Locale.ROOT).contains(needle);
        }
        @Override public String toString() { return name + "\n" + address; }
    }
    public static List<Entry> list(SharedPreferences prefs) {
        List<Entry> values = new ArrayList<>();
        JSONArray array;
        try {
            array = new JSONArray(prefs.getString("server_bookmarks", "[]"));
        } catch (JSONException | ClassCastException invalid) {
            return values;
        }
        Set<ServerAddress> seen = new HashSet<>();
        Set<String> shortcutIds = new HashSet<>();
        for (int i = 0; i < array.length() && values.size() < LIMIT; i++) {
            try {
                JSONObject entry = array.getJSONObject(i);
                ServerAddress address = ServerAddress.parse(entry.getString("address"));
                if (seen.add(address)) {
                    String id = entry.optString("shortcutId", "");
                    values.add(new Entry(entry.optString("name", "服务器"), address,
                            id.length() == 36 && shortcutIds.add(id) ? id : null));
                }
            } catch (JSONException | IllegalArgumentException invalid) {
                // Skip malformed entries saved by older versions.
            }
        }
        return values;
    }
    public static void remove(SharedPreferences prefs, String address) {
        ServerAddress endpoint = ServerAddress.parse(address);
        List<Entry> values = list(prefs);
        values.removeIf(entry -> entry.matches(endpoint));
        write(prefs, values);
    }
    public static void save(SharedPreferences prefs, String name, String address) {
        save(prefs, null, name, address);
    }

    static void save(SharedPreferences prefs, String oldAddress, String name, String address) {
        ServerAddress endpoint = ServerAddress.parse(address);
        ServerAddress previous = oldAddress == null ? null : ServerAddress.parse(oldAddress);
        List<Entry> values = list(prefs);
        String id = values.stream().filter(entry -> entry.matches(previous == null ? endpoint : previous))
                .findFirst().map(entry -> entry.shortcutId).orElse(null);
        values.removeIf(entry -> entry.matches(endpoint) || entry.matches(previous));
        values.add(0, new Entry(name.trim().isEmpty() ? "服务器" : name.trim(), endpoint, id));
        write(prefs, values);
    }

    static Entry forPinning(SharedPreferences prefs, String address) {
        List<Entry> values = list(prefs);
        for (int i = 0; i < values.size(); i++) {
            Entry entry = values.get(i);
            if (!entry.address.equals(address)) continue;
            if (entry.shortcutId == null) {
                entry = new Entry(entry.name, entry.endpoint, UUID.randomUUID().toString());
                values.set(i, entry);
                write(prefs, values);
            }
            return entry;
        }
        return null;
    }

    static boolean duplicateFriend(List<Entry> saved, ServerAddress endpoint, String oldAddress) {
        return saved.stream().anyMatch(e -> e.endpoint.sameHostAndPort(endpoint) && !e.address.equals(oldAddress));
    }

    static Entry findShortcut(SharedPreferences prefs, String id) {
        if (id == null || id.length() != 36) return null;
        return list(prefs).stream().filter(entry -> id.equals(entry.shortcutId)).findFirst().orElse(null);
    }

    private static void write(SharedPreferences prefs, List<Entry> values) {
        JSONArray array = new JSONArray();
        try {
            for (int i = 0; i < values.size() && i < LIMIT; i++) {
                Entry entry = values.get(i);
                array.put(new JSONObject().put("name", entry.name).put("address", entry.address)
                        .put("shortcutId", entry.shortcutId));
            }
        } catch (JSONException error) {
            throw new IllegalStateException(error);
        }
        prefs.edit().putString("server_bookmarks", array.toString()).apply();
    }
}
