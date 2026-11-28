package com.maplecraft;

import java.util.UUID;

/** A Home click authorizes one launch in this process. Restored Android intents cannot repeat it. */
public final class MaplePlayRequest {
    public static final String EXTRA_TOKEN = "maple_play_request";
    private static String pending;

    private MaplePlayRequest() {}

    public static synchronized String create() {
        pending = UUID.randomUUID().toString();
        return pending;
    }

    public static synchronized boolean isPending(String token) {
        return token != null && token.equals(pending);
    }

    public static synchronized boolean consume(String token) {
        if (!isPending(token)) return false;
        pending = null;
        return true;
    }
}
