package com.maplecraft;

import java.util.*;
import java.util.function.BiConsumer;

/** Touch controls share a key until its last owner releases it. UI-thread confined. */
public final class TouchKeyOwners {
    private final Map<Integer, Set<String>> owners = new LinkedHashMap<>();
    public void set(String owner, int key, boolean down, BiConsumer<Integer, Boolean> output) {
        Objects.requireNonNull(owner);
        Set<String> held = owners.get(key);
        if (down) {
            if (held == null) {
                held = new LinkedHashSet<>();
                held.add(owner);
                owners.put(key, held);
                output.accept(key, true);
            } else held.add(owner);
        } else if (held != null && held.remove(owner) && held.isEmpty()) {
            owners.remove(key);
            output.accept(key, false);
        }
    }
    public void releaseAll(BiConsumer<Integer, Boolean> output) {
        List<Integer> keys = new ArrayList<>(owners.keySet());
        owners.clear();
        for (int key : keys) output.accept(key, false);
    }
    public int heldCount() { return owners.size(); }
}
