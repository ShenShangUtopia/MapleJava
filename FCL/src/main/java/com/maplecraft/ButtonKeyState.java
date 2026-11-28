package com.maplecraft;

import java.util.*;
import java.util.function.BiConsumer;

/** Keeps a control's key held until all its event groups release it. */
public final class ButtonKeyState {
    private final Map<Integer, Set<Object>> held = new LinkedHashMap<>();

    public void send(Iterable<Integer> codes, boolean press, BiConsumer<Integer, Boolean> output) {
        send(this, codes, press, output);
    }

    public void send(Object event, Iterable<Integer> codes, boolean press, BiConsumer<Integer, Boolean> output) {
        for (int key : codes) {
            if (press) {
                Set<Object> events = held.computeIfAbsent(key,
                        ignored -> Collections.newSetFromMap(new IdentityHashMap<>()));
                boolean wasReleased = events.isEmpty();
                events.add(event);
                if (wasReleased) output.accept(key, true);
            } else {
                Set<Object> events = held.get(key);
                if (events != null && events.remove(event) && events.isEmpty()) {
                    held.remove(key);
                    output.accept(key, false);
                }
            }
        }
    }

    public void releaseAll(BiConsumer<Integer, Boolean> output) {
        List<Integer> keys = new ArrayList<>(held.keySet());
        held.clear();
        for (int key : keys) output.accept(key, false);
    }

    public Set<Integer> held() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(held.keySet()));
    }
}
