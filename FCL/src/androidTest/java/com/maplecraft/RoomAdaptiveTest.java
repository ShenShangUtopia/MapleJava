package com.maplecraft;

import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ScrollView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class RoomAdaptiveTest {
    @Test public void formFollowsCurrentPaneWidthWithoutReplacingItsFields() {
        try (ActivityScenario<RoomActivity> scenario = ActivityScenario.launch(RoomActivity.class)) {
            scenario.onActivity(panel -> {
                ScrollView scroll = scrollIn(panel.findViewById(android.R.id.content));
                assertNotNull(scroll);
                EditText port = field(scroll, "游戏局域网端口");
                port.setText("25566");
                float density = panel.getResources().getDisplayMetrics().density;
                for (int widthDp : new int[]{320, 960, 240, 680}) {
                    int width = Math.round(widthDp * density);
                    scroll.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(Math.round(400 * density), View.MeasureSpec.EXACTLY));
                    scroll.layout(0, 0, width, scroll.getMeasuredHeight());
                    View form = scroll.getChildAt(0);
                    int contentWidth = Math.min(width, Math.round(680 * density));
                    assertEquals(contentWidth, form.getWidth());
                    assertEquals((width - contentWidth) / 2, form.getLeft());
                    assertSame(port, field(scroll, "游戏局域网端口"));
                    assertEquals("25566", port.getText().toString());
                }
            });
        }
    }

    @Test public void recreationPreservesInvitationAndEditingPositionInMemory() {
        try (ActivityScenario<RoomActivity> scenario = ActivityScenario.launch(RoomActivity.class)) {
            scenario.onActivity(panel -> {
                ScrollView scroll = scrollIn(panel.findViewById(android.R.id.content));
                field(scroll, "分享给对方的数字IP").setText("192.168.1.55");
                EditText code = field(scroll, "粘贴以 MJ1- 开头的房间码");
                code.requestFocus();
                code.setText("MJ1-test-draft");
                code.setSelection(4, 8);
                assertFalse(code.isSaveEnabled());
            });
            scenario.recreate();
            scenario.onActivity(panel -> {
                ScrollView scroll = scrollIn(panel.findViewById(android.R.id.content));
                assertEquals("192.168.1.55", field(scroll, "分享给对方的数字IP").getText().toString());
                EditText code = field(scroll, "粘贴以 MJ1- 开头的房间码");
                assertEquals("MJ1-test-draft", code.getText().toString());
                assertTrue(code.hasFocus());
                assertEquals(4, code.getSelectionStart());
                assertEquals(8, code.getSelectionEnd());
            });
        }
    }

    private static EditText field(ScrollView scroll, String hint) {
        ViewGroup form = (ViewGroup) scroll.getChildAt(0);
        for (int i = 0; i < form.getChildCount(); i++) {
            if (form.getChildAt(i) instanceof EditText editor && hint.contentEquals(editor.getHint())) return editor;
        }
        throw new AssertionError(hint);
    }

    private static ScrollView scrollIn(View view) {
        if (view instanceof ScrollView scroll) return scroll;
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                ScrollView scroll = scrollIn(group.getChildAt(i));
                if (scroll != null) return scroll;
            }
        }
        return null;
    }
}
