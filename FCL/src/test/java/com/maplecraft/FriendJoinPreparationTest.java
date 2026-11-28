package com.maplecraft;

import org.junit.Test;
import java.util.concurrent.TimeUnit;
import static org.junit.Assert.*;

public class FriendJoinPreparationTest {
    private final ServerAddress first = ServerAddress.parse("first.example");
    private final ServerAddress second = ServerAddress.parse("second.example");
    private final long afterSetup = TimeUnit.MINUTES.toNanos(30);

    @Test public void acceptedJoinSurvivesSetupAndTransfersExactlyOnce() {
        String original = FriendJoinRequest.create(first, 0);
        FriendJoinRequest.Preparation setup = new FriendJoinRequest.Preparation();
        setup.claim(original, 1);
        assertNull(FriendJoinRequest.take(original, 2));
        setup.claim(original, afterSetup); // The recreated splash gets the same ViewModel.
        String fresh = setup.handOff(afterSetup);
        assertNotNull(fresh);
        assertNotEquals(original, fresh);
        assertNull(setup.handOff(afterSetup));
        assertSame(first, FriendJoinRequest.take(fresh, afterSetup + 1));
        assertNull(FriendJoinRequest.take(fresh, afterSetup + 2));
    }

    @Test public void expiredOrSupersededRequestCannotBeRevived() {
        String expired = FriendJoinRequest.create(first, 0);
        FriendJoinRequest.Preparation staleSetup = new FriendJoinRequest.Preparation();
        staleSetup.claim(expired, afterSetup);
        assertNull(staleSetup.handOff(afterSetup + 1));

        String valid = FriendJoinRequest.create(first, afterSetup + 2);
        staleSetup.claim(valid, afterSetup + 3);
        String newer = FriendJoinRequest.create(second, afterSetup + 4);
        assertNull(staleSetup.handOff(afterSetup + 5));
        assertSame(second, FriendJoinRequest.take(newer, afterSetup + 6));
    }

    @Test public void abandonedHandoffStillExpires() {
        String token = FriendJoinRequest.create(first, 0);
        FriendJoinRequest.Preparation setup = new FriendJoinRequest.Preparation();
        setup.claim(token, 1);
        String fresh = setup.handOff(afterSetup);
        assertNull(FriendJoinRequest.take(fresh, afterSetup + TimeUnit.MINUTES.toNanos(5)));
    }
}
