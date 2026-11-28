package com.maplecraft;

import android.app.Instrumentation;
import android.content.*;
import android.view.*;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.tungsten.fcl.control.*;
import com.tungsten.fcl.control.view.ControlButton;
import com.tungsten.fcl.control.view.ControlDirection;
import com.tungsten.fcl.control.data.*;
import org.junit.*;
import org.junit.runner.RunWith;
import java.util.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class MapleInputTest {
 private final Instrumentation i=InstrumentationRegistry.getInstrumentation();
 @Before public void metrics(){i.runOnMainSync(()->com.mio.util.DisplayUtil.INSTANCE.setCurrentDisplayMetrics(i.getTargetContext().getResources().getDisplayMetrics()));}
 private static final class Menu extends GameMenu {
  final List<String> events=new ArrayList<>();
  final FCLInput input=new FCLInput(this){@Override public void sendKeyEvent(int code,boolean down){events.add(code+":"+down);}};
  @Override public FCLInput getInput(){return input;}
  private final com.tungsten.fcl.control.view.ViewManager views=new com.tungsten.fcl.control.view.ViewManager(this){
   @Override public float resolveAlpha(com.tungsten.fcl.control.view.CustomView view){return 1f;}
  };
  @Override public com.tungsten.fcl.control.view.ViewManager getViewManager(){return views;}
 }
 private ControlButton button(Menu menu){Context c=new android.view.ContextThemeWrapper(i.getTargetContext(),androidx.appcompat.R.style.Theme_AppCompat);return new ControlButton(c,menu,null);}
 private void touch(ControlButton button,int action){MotionEvent e=MotionEvent.obtain(0,android.os.SystemClock.uptimeMillis(),action,10,10,0);try{button.onTouchEvent(e);}finally{e.recycle();}}
 @Test public void cancelledButtonReleasesPointerWithoutClearingOtherOwner(){i.runOnMainSync(()->{
  Menu m=new Menu();ControlButton a=button(m),b=button(m);
  m.input.setPointerId(a.getData().getId());touch(a,MotionEvent.ACTION_CANCEL);assertNull(m.input.getPointerId());
  m.input.setPointerId(b.getData().getId());a.releaseInput();assertEquals(b.getData().getId(),m.input.getPointerId());
  b.releaseInput();assertNull(m.input.getPointerId());
 });}
 private com.tungsten.fcl.control.view.ControlDirection direction(Menu m)throws Exception{
  Context c=new android.view.ContextThemeWrapper(i.getTargetContext(),androidx.appcompat.R.style.Theme_AppCompat);
  com.tungsten.fcl.control.view.ControlDirection d=new com.tungsten.fcl.control.view.ControlDirection(c,m,false,null);
  d.setLayoutParams(new android.widget.RelativeLayout.LayoutParams(128,128));
  d.getData().getBaseInfo().setVisibilityType(BaseInfoData.VisibilityType.ALWAYS);
  java.lang.reflect.Method notify=d.getClass().getDeclaredMethod("notifyData");notify.setAccessible(true);notify.invoke(d);return d;
 }
 private String directionOwner(com.tungsten.fcl.control.view.ControlDirection d,String name)throws Exception{
  java.lang.reflect.Field f=d.getClass().getDeclaredField(name);f.setAccessible(true);return (String)f.get(d);
 }
 @Test public void removedDirectionReleasesLockedForward()throws Exception{
  Menu[] m={null};i.runOnMainSync(()->{try{
   m[0]=new Menu();com.tungsten.fcl.control.view.ControlDirection d=direction(m[0]);
   int key=d.getData().getEvent().upKeycodeList().iterator().next();m[0].input.sendTouchKey(directionOwner(d,"upOwner"),key,true);
   d.removeListener();
  }catch(Exception e){throw new AssertionError(e);}});
  i.waitForIdleSync();i.runOnMainSync(()->{assertEquals(2,m[0].events.size());assertTrue(m[0].events.get(0).endsWith(":true"));assertTrue(m[0].events.get(1).endsWith(":false"));});
 }
 @Test public void hiddenDirectionReleasesToggledSneak()throws Exception{
  Menu[] m={null};i.runOnMainSync(()->{try{
   m[0]=new Menu();com.tungsten.fcl.control.view.ControlDirection d=direction(m[0]);d.getData().getEvent().setSneak(true);
   java.lang.reflect.Method toggle=d.getClass().getDeclaredMethod("handleDoubleEvent",boolean.class);toggle.setAccessible(true);toggle.invoke(d,true);
   d.setParentVisibility(false);
  }catch(Exception e){throw new AssertionError(e);}});
  i.waitForIdleSync();i.runOnMainSync(()->{assertEquals(2,m[0].events.size());assertTrue(m[0].events.get(1).endsWith(":false"));});
 }
 @Test public void cancelReleasesKeyWithoutClickOrDoubleClick(){i.runOnMainSync(()->{
  Menu m=new Menu();ControlButton b=button(m);b.getData().getEvent().getPressEvent().outputKeycodesList().add(17);b.getData().getEvent().getClickEvent().outputKeycodesList().add(16);b.getData().getEvent().getDoubleClickEvent().outputKeycodesList().add(18);
  touch(b,MotionEvent.ACTION_DOWN);touch(b,MotionEvent.ACTION_CANCEL);touch(b,MotionEvent.ACTION_DOWN);touch(b,MotionEvent.ACTION_CANCEL);
  assertEquals(Arrays.asList("17:true","17:false","17:true","17:false"),m.events);
 });}
 @Test public void upReleasesBothPressAndLongPressKeys(){i.runOnMainSync(()->{
  try{Menu m=new Menu();ControlButton b=button(m);b.getData().getEvent().getPressEvent().outputKeycodesList().add(17);b.getData().getEvent().getLongPressEvent().outputKeycodesList().add(31);
   touch(b,MotionEvent.ACTION_DOWN);java.lang.reflect.Method method=ControlButton.class.getDeclaredMethod("handleLongPressEvent",boolean.class);method.setAccessible(true);method.invoke(b,true);touch(b,MotionEvent.ACTION_UP);
   assertEquals(Arrays.asList("17:true","31:true","17:false","31:false"),m.events);
  }catch(Exception e){throw new AssertionError(e);}
 });}
 @Test public void cancelClearsAutoKeepAndDelayedLongPress()throws Exception{
  final Menu[] m={null};i.runOnMainSync(()->{m[0]=new Menu();ControlButton b=button(m[0]);b.getData().getEvent().getPressEvent().setAutoKeep(true);b.getData().getEvent().getPressEvent().outputKeycodesList().add(42);b.getData().getEvent().getLongPressEvent().outputKeycodesList().add(31);touch(b,MotionEvent.ACTION_DOWN);touch(b,MotionEvent.ACTION_CANCEL);});
  Thread.sleep(550);i.runOnMainSync(()->assertEquals(Arrays.asList("42:true","42:false"),m[0].events));
 }
 @Test public void cancelRemovesQueuedAutoClick()throws Exception{
  final Menu[] m={null};i.runOnMainSync(()->{m[0]=new Menu();ControlButton b=button(m[0]);ButtonEventData.Event e=b.getData().getEvent().getPressEvent();e.setAutoKeep(true);e.setAutoClick(true);e.outputKeycodesList().add(42);touch(b,MotionEvent.ACTION_DOWN);touch(b,MotionEvent.ACTION_CANCEL);});Thread.sleep(100);i.runOnMainSync(()->assertTrue(m[0].events.toString(),m[0].events.isEmpty()));
 }
 @Test public void twoButtonsSharingKeyReleaseOnlyAfterLastOwner(){i.runOnMainSync(()->{
  Menu m=new Menu();ControlButton a=button(m),b=button(m);a.getData().getEvent().getPressEvent().outputKeycodesList().add(17);b.getData().getEvent().getPressEvent().outputKeycodesList().add(17);
  touch(a,MotionEvent.ACTION_DOWN);touch(b,MotionEvent.ACTION_DOWN);touch(a,MotionEvent.ACTION_CANCEL);assertEquals(Arrays.asList("17:true"),m.events);touch(b,MotionEvent.ACTION_UP);assertEquals(Arrays.asList("17:true","17:false"),m.events);
 });}
 @Test public void directionOwnerAndButtonDoNotReleaseEachOther(){i.runOnMainSync(()->{
  Menu m=new Menu();ControlButton b=button(m);b.getData().getEvent().getPressEvent().outputKeycodesList().add(42);m.input.sendTouchKey("direction:fixture:sneak",42,true);touch(b,MotionEvent.ACTION_DOWN);m.input.sendTouchKey("direction:fixture:sneak",42,false);assertEquals(Arrays.asList("42:true"),m.events);touch(b,MotionEvent.ACTION_UP);assertEquals(Arrays.asList("42:true","42:false"),m.events);m.input.releaseTouchKeys();assertEquals(2,m.events.size());
 });}
 @Test public void replacingButtonDataKeepsReleaseOwnerStable(){i.runOnMainSync(()->{
  Menu m=new Menu();ControlButton b=button(m);b.getData().getEvent().getPressEvent().outputKeycodesList().add(17);touch(b,MotionEvent.ACTION_DOWN);ControlButtonData replacement=new ControlButtonData(java.util.UUID.randomUUID().toString());b.setData(replacement);touch(b,MotionEvent.ACTION_CANCEL);assertEquals(Arrays.asList("17:true","17:false"),m.events);m.input.releaseTouchKeys();assertEquals(2,m.events.size());
 });}
 @Test public void replacingButtonDataDoesNotStrandCachedOwner(){i.runOnMainSync(()->{
  Menu m=new Menu();ControlButton b=button(m);b.getData().getEvent().getPressEvent().outputKeycodesList().add(17);touch(b,MotionEvent.ACTION_DOWN);
  ControlButtonData replacement=new ControlButtonData(java.util.UUID.randomUUID().toString());replacement.getEvent().getPressEvent().outputKeycodesList().add(17);b.setData(replacement);touch(b,MotionEvent.ACTION_CANCEL);m.input.releaseTouchKeys();assertEquals(Arrays.asList("17:true","17:false"),m.events);
 });}

 @Test public void hidingControlsReleasesKeysAndPassesNewTouchesThrough() {
  TouchTestActivity activity = (TouchTestActivity) i.startActivitySync(
    new Intent(i.getTargetContext(), TouchTestActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
  try {
   Menu[] menu = new Menu[1];
   android.widget.FrameLayout[] surface = new android.widget.FrameLayout[1];
   ControlButton[] control = new ControlButton[1];
   ControlDirection[] direction = new ControlDirection[1];
   int[] fallbackTouches = {0};
   long[] originalDown = new long[1];
   i.runOnMainSync(() -> {
    Menu m = menu[0] = new Menu();
    Context context = new ContextThemeWrapper(activity, androidx.appcompat.R.style.Theme_AppCompat);
    android.widget.FrameLayout layout = surface[0] = new android.widget.FrameLayout(context);
    View fallback = new View(context);
    fallback.setOnTouchListener((view, event) -> {
     if (event.getActionMasked() == MotionEvent.ACTION_DOWN) fallbackTouches[0]++;
     return true;
    });
    layout.addView(fallback, new android.widget.FrameLayout.LayoutParams(-1, -1));
    ControlButton button = control[0] = new ControlButton(context, m, null);
    button.getData().getBaseInfo().setVisibilityType(BaseInfoData.VisibilityType.ALWAYS);
    button.getData().getBaseInfo().setXPosition(100);
    button.getData().getBaseInfo().setYPosition(100);
    button.getData().getEvent().getPressEvent().setAutoKeep(true);
    button.getData().getEvent().getPressEvent().outputKeycodesList().add(17);
    button.getData().getEvent().getClickEvent().outputKeycodesList().add(16);
    layout.addView(button, new android.widget.FrameLayout.LayoutParams(128, 128));
    ControlDirection pad = direction[0] = new ControlDirection(context, m, false, null);
    pad.getData().getBaseInfo().setVisibilityType(BaseInfoData.VisibilityType.ALWAYS);
    pad.getData().getBaseInfo().setXPosition(600);
    pad.getData().getBaseInfo().setYPosition(100);
    pad.getData().getEvent().upKeycodeList().setAll(31);
    layout.addView(pad, new android.widget.FrameLayout.LayoutParams(128, 128));
    activity.setContentView(layout);
   });
   i.waitForIdleSync();

   i.runOnMainSync(() -> {
    ControlButton button = control[0];
    ControlDirection pad = direction[0];
    assertEquals(View.VISIBLE, button.getVisibility());
    assertEquals(View.VISIBLE, pad.getVisibility());
    long down = originalDown[0] = android.os.SystemClock.uptimeMillis();
    dispatchAt(surface[0], button, MotionEvent.ACTION_DOWN, down);
    assertEquals(Arrays.asList("17:true"), menu[0].events);
    try {
     int up = pad.getData().getEvent().upKeycodeList().iterator().next();
     menu[0].input.sendTouchKey(directionOwner(pad, "upOwner"), up, true);
    } catch (Exception failure) {
     throw new AssertionError(failure);
    }
    menu[0].setHideAllViews(true);
    assertEquals(View.INVISIBLE, button.getVisibility());
    assertEquals(View.INVISIBLE, pad.getVisibility());
   });
   i.waitForIdleSync();

   i.runOnMainSync(() -> {
    Menu m = menu[0];
    List<String> released = Arrays.asList("17:true", "31:true", "17:false", "31:false");
    assertEquals(released, m.events);
    m.setHideAllViews(false);
    dispatchAt(surface[0], control[0], MotionEvent.ACTION_UP, originalDown[0]);
    assertEquals("showing controls must not turn an interrupted touch into a click",
      released, m.events);

    m.setHideAllViews(true);
    long down = android.os.SystemClock.uptimeMillis();
    dispatchAt(surface[0], control[0], MotionEvent.ACTION_DOWN, down);
    dispatchAt(surface[0], control[0], MotionEvent.ACTION_UP, down);
    assertEquals(1, fallbackTouches[0]);
    assertEquals(released, m.events);
    direction[0].setParentVisibility(false);
    m.setHideAllViews(false);
   });
   i.waitForIdleSync();
   i.runOnMainSync(() -> {
    assertEquals(View.VISIBLE, control[0].getVisibility());
    assertEquals(View.GONE, direction[0].getVisibility());
    long down = android.os.SystemClock.uptimeMillis();
    dispatchAt(surface[0], control[0], MotionEvent.ACTION_DOWN, down);
    dispatchAt(surface[0], control[0], MotionEvent.ACTION_CANCEL, down);
    assertEquals(Arrays.asList("17:true", "31:true", "17:false", "31:false", "17:true", "17:false"), menu[0].events);
   });
  } finally {
   i.runOnMainSync(activity::finish);
  }
 }

 private void dispatchAt(View root, View target, int action, long downTime) {
  MotionEvent event = MotionEvent.obtain(downTime, android.os.SystemClock.uptimeMillis(), action,
    target.getX() + target.getWidth() / 2f, target.getY() + target.getHeight() / 2f, 0);
  try {
   root.dispatchTouchEvent(event);
  } finally {
   event.recycle();
  }
 }

 private void multi(TouchTestActivity.Pad pad,int action,int count){MotionEvent.PointerProperties[] p=new MotionEvent.PointerProperties[count];MotionEvent.PointerCoords[] c=new MotionEvent.PointerCoords[count];for(int n=0;n<count;n++){p[n]=new MotionEvent.PointerProperties();p[n].id=n;p[n].toolType=MotionEvent.TOOL_TYPE_FINGER;c[n]=new MotionEvent.PointerCoords();c[n].x=pad.getWidth()*(n==0?.16f:.5f);c[n].y=pad.getHeight()*.08f;c[n].pressure=1;c[n].size=1;}MotionEvent e=MotionEvent.obtain(0,android.os.SystemClock.uptimeMillis(),action,count,p,c,0,0,1,1,0,0,android.view.InputDevice.SOURCE_TOUCHSCREEN,0);try{pad.onTouchEvent(e);}finally{e.recycle();}}
 @Test public void diagnosticMultiTouchReleasesOneFingerThenCancelsAll(){TouchTestActivity a=(TouchTestActivity)i.startActivitySync(new Intent(i.getTargetContext(),TouchTestActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));i.waitForIdleSync();i.runOnMainSync(()->{try{
  java.lang.reflect.Field field=TouchTestActivity.class.getDeclaredField("pad");field.setAccessible(true);TouchTestActivity.Pad pad=(TouchTestActivity.Pad)field.get(a);assertTrue(pad.getWidth()>0);
  multi(pad,MotionEvent.ACTION_DOWN,1);assertEquals(1,pad.activeCount());multi(pad,MotionEvent.ACTION_POINTER_DOWN|(1<<8),2);assertEquals(2,pad.activeCount());multi(pad,MotionEvent.ACTION_POINTER_UP|(1<<8),2);assertEquals(1,pad.activeCount());multi(pad,MotionEvent.ACTION_CANCEL,1);assertEquals(0,pad.activeCount());a.finish();
 }catch(Exception e){throw new AssertionError(e);}});}
}
