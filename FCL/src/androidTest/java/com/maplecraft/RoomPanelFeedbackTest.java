package com.maplecraft;

import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class RoomPanelFeedbackTest {
    @Test public void readyHostCanCopyWithoutDisplayingInvitationSecret() {
        try (ActivityScenario<RoomActivity> scene = ActivityScenario.launch(RoomActivity.class)) {
            scene.onActivity(panel -> {
                String secret = "MJ1-private-test-value";
                panel.render(new RoomService.State(true, true, true, "房间已开启", secret, 19001, 2));
                View root = panel.findViewById(android.R.id.content);
                assertNull(find(root, secret, false));
                assertNotNull(find(root, "本机监听端口：19001", false));
                assertEquals(View.VISIBLE, find(root, "复制房间码", false).getVisibility());
                assertFalse(find(root, "粘贴房间码并连接", false).isEnabled());
                panel.render(new RoomService.State(false, false, false, "直连房间已停止", "", 0, 0));
                assertTrue(find(root, "粘贴房间码并连接", false).isEnabled());
                assertFalse(find(root, "停止当前联机", false).isEnabled());
            });
        }
    }

    @Test public void invalidWorldPortFocusesTheEditableField() {
        try (ActivityScenario<RoomActivity> scene = ActivityScenario.launch(RoomActivity.class)) {
            scene.onActivity(panel -> {
                View root = panel.findViewById(android.R.id.content);
                ((EditText) find(root, "分享给对方的数字IP", true)).setText("192.168.1.4");
                EditText port = (EditText) find(root, "游戏局域网端口", true);
                port.setText("");
                try {
                    find(root, "开启手机房间", false).performClick();
                    assertTrue(port.hasFocus());
                    assertNotNull(port.getError());
                } finally {
                    // Dismiss the transient error window before closing this separate room task.
                    port.setError(null);
                    port.clearFocus();
                    panel.finishAndRemoveTask();
                }
            });
        }
    }

    private static View find(View view, String needle, boolean hint) {
        if (view instanceof TextView label) {
            CharSequence text = hint ? label.getHint() : label.getText();
            if (text != null && text.toString().contains(needle)) return view;
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = find(group.getChildAt(i), needle, hint);
                if (found != null) return found;
            }
        }
        return null;
    }
}
