package com.maplecraft;

import org.junit.Test;
import static org.junit.Assert.*;

public final class FriendInstallRequestTest {
    private final FriendInstallRequest request = new FriendInstallRequest();
    private final ServerAddress endpoint = ServerAddress.parse("friend.example");
    private final Object page = new Object();
    private final Object task = new Object();

    @Test public void onlySelectedInstallerCanCompleteTheJoinOnce() {
        request.begin(endpoint);
        request.selectPage(page);
        request.start(new Object(), new Object());
        request.start(page, task);
        assertNull(request.finish(new Object()));
        request.leavePage(new Object());
        assertSame(endpoint, request.finish(task));
        assertNull(request.finish(task));
    }

    @Test public void leavingGameTabOrBackingOutDiscardsTheTarget() {
        request.begin(endpoint);
        request.clear();
        request.selectPage(page);
        request.start(page, task);
        assertNull(request.finish(task));
        request.begin(endpoint);
        request.selectPage(page);
        request.start(page, task);
        request.leavePage(page);
        assertNull(request.finish(task));
    }

    @Test public void cancelledInstallCannotConsumeAnotherJoinOnLateCompletion() {
        request.begin(endpoint);
        request.selectPage(page);
        request.start(page, task);
        request.finish(task);
        Object next = new Object();
        request.begin(endpoint);
        request.selectPage(page);
        request.start(page, next);
        assertNull(request.finish(task));
        assertSame(endpoint, request.finish(next));
    }
}
