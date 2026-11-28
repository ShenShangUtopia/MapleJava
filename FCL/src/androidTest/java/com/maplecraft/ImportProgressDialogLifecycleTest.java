package com.maplecraft;

import androidx.test.platform.app.InstrumentationRegistry;
import android.content.Intent;
import android.widget.TextView;
import org.junit.Test;
import static org.junit.Assert.*;

public class ImportProgressDialogLifecycleTest {
    @Test public void queuedUpdateDoesNotTouchDismissedView() throws Exception {
        var i = InstrumentationRegistry.getInstrumentation();
        var activity = i.startActivitySync(new Intent(i.getTargetContext(), MapleHomeActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        ImportProgressDialog[] dialog = new ImportProgressDialog[1];
        i.runOnMainSync(() -> {
            dialog[0] = new ImportProgressDialog(activity, "Lifecycle test").show();
            dialog[0].update("before", 1, 10);
            dialog[0].dismiss();
        });
        try {
            dialog[0].update("after dismiss", 2, 10);
            i.waitForIdleSync();
            var field = ImportProgressDialog.class.getDeclaredField("stage"); field.setAccessible(true);
            i.runOnMainSync(() -> assertEquals("before", ((TextView) get(field, dialog[0])).getText().toString()));
        } finally { i.runOnMainSync(activity::finish); }
    }
    private static Object get(java.lang.reflect.Field field, Object object) {
        try { return field.get(object); } catch (Exception e) { throw new AssertionError(e); }
    }
}
