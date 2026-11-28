package com.tungsten.fcl.activity;

import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public final class JvmSessionTest {
    @Test public void staleGameEntryFinishesWithoutClearingAnActivePreparation() {
        String ticket = JVMActivity.reserveLaunch(ApplicationProvider.getApplicationContext());
        assertNotNull(ticket);
        try (ActivityScenario<JVMActivity> session = ActivityScenario.launch(JVMActivity.class)) {
            assertEquals(Lifecycle.State.DESTROYED, session.getState());
            assertTrue(JVMActivity.hasLaunchInProgress());
        } finally {
            JVMActivity.releasePreparation(ticket);
        }
        assertFalse(JVMActivity.hasLaunchInProgress());
    }
}
