package com.maplecraft;

import java.util.Objects;
import java.util.UUID;

/** Owns the single embedded JVM from preparation through the activity handoff. */
public final class JvmLaunchGate<T> {
    private enum Phase { PREPARING, OFFERED, ATTACHED, RUNNING }

    private String ticket;
    private Phase phase;
    private T handoff;

    public synchronized String reserve() {
        if (ticket != null) return null;
        ticket = UUID.randomUUID().toString();
        phase = Phase.PREPARING;
        return ticket;
    }

    public synchronized boolean isBusy() {
        return ticket != null;
    }

    public synchronized boolean isRunning() {
        return phase == Phase.RUNNING;
    }

    public synchronized boolean isRunning(String id) {
        return owns(id, Phase.RUNNING);
    }

    public synchronized void offer(String id, T payload) {
        if (!owns(id, Phase.PREPARING)) throw new IllegalStateException("JVM launch is no longer reserved");
        handoff = Objects.requireNonNull(payload);
        phase = Phase.OFFERED;
    }

    public synchronized T attach(String id) {
        if (!owns(id, Phase.OFFERED)) return null;
        T payload = handoff;
        handoff = null;
        phase = Phase.ATTACHED;
        return payload;
    }

    public synchronized boolean startRuntime(String id) {
        if (!owns(id, Phase.ATTACHED)) return false;
        phase = Phase.RUNNING;
        return true;
    }

    /** Revoke a handoff even if the activity has attached, while the JVM has not started. */
    public synchronized void cancelHandoff(String id) {
        release(id, Phase.OFFERED);
        release(id, Phase.ATTACHED);
    }

    public synchronized void releasePreparation(String id) {
        release(id, Phase.PREPARING);
    }

    public synchronized void expireHandoff(String id) {
        release(id, Phase.OFFERED);
    }

    public synchronized void releaseUnstartedActivity(String id) {
        release(id, Phase.ATTACHED);
    }

    private boolean owns(String id, Phase expected) {
        return ticket != null && ticket.equals(id) && phase == expected;
    }

    private void release(String id, Phase expected) {
        if (owns(id, expected)) {
            ticket = null;
            phase = null;
            handoff = null;
        }
    }
}
