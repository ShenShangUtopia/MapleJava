package com.maplecraft;

import android.content.Context;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

@RunWith(AndroidJUnit4.class)
public class FriendRowResizeTest {
    @Test public void compactAndExpandedLayoutsRetainBothActions() {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        instrumentation.runOnMainSync(() -> {
            Context context = instrumentation.getTargetContext();
            MapleHomeActivity.FriendRow row = new MapleHomeActivity.FriendRow(context);
            Button join = new Button(context);
            Button details = new Button(context);
            details.setText("连接详情");
            row.addView(join, new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(details, new LinearLayout.LayoutParams(-2, -2));
            for (int width : new int[] {240, 640, 240}) {
                int pixels = Math.round(width * context.getResources().getDisplayMetrics().density);
                row.measure(View.MeasureSpec.makeMeasureSpec(pixels, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                assertEquals(width == 240 ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL, row.getOrientation());
                assertSame(join, row.getChildAt(0));
                assertSame(details, row.getChildAt(1));
            }
        });
    }
}
