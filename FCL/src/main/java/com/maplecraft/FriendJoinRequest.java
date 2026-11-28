package com.maplecraft;

import android.content.Intent;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModel;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** Carries a user-initiated join through the launcher without changing saved server settings. */
public final class FriendJoinRequest {
    public static final String EXTRA_TOKEN = "com.maplecraft.FRIEND_JOIN";
    private static final long MAX_AGE = TimeUnit.MINUTES.toNanos(5);
    private static final Set<String> CONNECTION_OPTIONS = Set.of(
            "--server", "--port", "--quickPlayMultiplayer", "--quickPlaySingleplayer", "--quickPlayRealms");
    private static String token;
    private static ServerAddress endpoint;
    private static long createdAt;
    private static long generation;

    private FriendJoinRequest() {}

    @Nullable
    public static String tokenFrom(Intent intent) {
        String supplied = intent.getStringExtra(EXTRA_TOKEN);
        return supplied == null || supplied.isBlank() ? null : supplied;
    }

    public static String create(ServerAddress address) {
        return create(address, System.nanoTime());
    }

    static synchronized String create(ServerAddress address, long now) {
        generation++;
        endpoint = address;
        token = UUID.randomUUID().toString();
        createdAt = now;
        return token;
    }

    public static ServerAddress take(String suppliedToken) {
        return take(suppliedToken, System.nanoTime());
    }

    static synchronized ServerAddress take(String suppliedToken, long now) {
        if (token == null || !token.equals(suppliedToken)) return null;
        ServerAddress requested = now - createdAt < MAX_AGE ? endpoint : null;
        token = null;
        endpoint = null;
        return requested;
    }

    /** The private splash activity owns an accepted join while first-run setup is on screen. */
    public static final class Preparation extends ViewModel {
        private ServerAddress accepted;
        private long acceptedGeneration;

        public void claim(String suppliedToken) {
            claim(suppliedToken, System.nanoTime());
        }

        void claim(String suppliedToken, long now) {
            synchronized (FriendJoinRequest.class) {
                if (accepted != null) return;
                accepted = take(suppliedToken, now);
                acceptedGeneration = generation;
            }
        }

        public String handOff() {
            return handOff(System.nanoTime());
        }

        String handOff(long now) {
            synchronized (FriendJoinRequest.class) {
                ServerAddress address = accepted;
                accepted = null;
                if (address == null || acceptedGeneration != generation) return null;
                return create(address, now);
            }
        }
    }

    public static List<String> withoutConflictingConnectionOptions(List<String> arguments) {
        List<String> remaining = new ArrayList<>(arguments.size());
        for (int i = 0; i < arguments.size(); i++) {
            String argument = arguments.get(i);
            int equals = argument.indexOf('=');
            String option = equals < 0 ? argument : argument.substring(0, equals);
            if (!CONNECTION_OPTIONS.contains(option)) {
                remaining.add(argument);
            } else if (equals < 0 && i + 1 < arguments.size() && !arguments.get(i + 1).startsWith("--")) {
                i++;
            }
        }
        return remaining;
    }
}
