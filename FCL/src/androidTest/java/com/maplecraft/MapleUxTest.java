package com.maplecraft;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.json.JSONObject;
import java.io.*;
import java.util.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class MapleUxTest {
 private final Instrumentation i=InstrumentationRegistry.getInstrumentation();
 private MapleHomeActivity launch(){return (MapleHomeActivity)i.startActivitySync(new Intent(i.getTargetContext(),MapleHomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}
 private View find(View v,String t){if(v instanceof TextView && t.contentEquals(((TextView)v).getText())){View c=v;while(!c.isClickable()&&c.getParent() instanceof View)c=(View)c.getParent();return c.isClickable()?c:v;}if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int n=0;n<g.getChildCount();n++){View r=find(g.getChildAt(n),t);if(r!=null)return r;}}return null;}
 private EditText input(View v,String label){if(v instanceof EditText && label.contentEquals(v.getContentDescription()))return (EditText)v;if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int n=0;n<g.getChildCount();n++){EditText r=input(g.getChildAt(n),label);if(r!=null)return r;}}return null;}
 @Test public void draftSurvivesBackAndActivityRecreation(){
  MapleHomeActivity a=launch();
  i.runOnMainSync(()->{View root=a.getWindow().getDecorView();find(root,"和电脑玩").performClick();input(root,"服务器名称").setText("测试保留");input(root,"地址，例如 192.168.1.20:25565").setText("192.168.1.9:25565");a.onBackPressed();assertNotNull(find(root,"局域网"));find(root,"和电脑玩").performClick();assertEquals("测试保留",input(root,"服务器名称").getText().toString());});
  Instrumentation.ActivityMonitor monitor=i.addMonitor(MapleHomeActivity.class.getName(),null,false);
  i.runOnMainSync(a::recreate);
  Activity restored=monitor.waitForActivityWithTimeout(20000);i.removeMonitor(monitor);assertNotNull("activity recreated",restored);
  i.runOnMainSync(()->{View root=restored.getWindow().getDecorView();assertEquals("192.168.1.9:25565",input(root,"地址，例如 192.168.1.20:25565").getText().toString());restored.finish();});
 }
 @Test public void renderScalePreservesOtherSettingsAndRestores()throws Exception{
  File dir=new File(i.getTargetContext().getCacheDir(),"scale-test");dir.mkdirs();File menu=new File(dir,"menu_setting.json");
  try(FileOutputStream out=new FileOutputStream(menu)){out.write("{\"windowScale\":0.9,\"forceResolution\":true,\"cursorOffset\":17}".getBytes("UTF-8"));}
  RenderScale.Settings original=RenderScale.current(dir);assertTrue(original.forced);assertEquals(1920,original.width);assertEquals(1080,original.height);assertFalse(original.canRestore);
  RenderScale.apply(dir,.5);JSONObject after=new JSONObject(new String(java.nio.file.Files.readAllBytes(menu.toPath()),"UTF-8"));assertEquals(.5,after.getDouble("windowScale"),0);assertFalse(after.getBoolean("forceResolution"));assertEquals(17,after.getInt("cursorOffset"));
  RenderScale.Settings updated=RenderScale.current(dir);assertEquals(.5,updated.scale,0);assertFalse(updated.forced);assertTrue(updated.canRestore);
  RenderScale.apply(dir,.75);RenderScale.restore(dir);JSONObject old=new JSONObject(new String(java.nio.file.Files.readAllBytes(menu.toPath()),"UTF-8"));assertEquals(.9,old.getDouble("windowScale"),0);assertTrue(old.getBoolean("forceResolution"));assertEquals(17,old.getInt("cursorOffset"));assertFalse(new File(dir,"maple_render_backup.json").exists());
  assertFalse(RenderScale.current(dir).canRestore);
  try(FileOutputStream out=new FileOutputStream(menu)){out.write("not-json".getBytes("UTF-8"));}
  try{RenderScale.apply(dir,.5);fail("corrupt config must not be replaced");}catch(org.json.JSONException expected){}
  assertEquals("not-json",new String(java.nio.file.Files.readAllBytes(menu.toPath()),"UTF-8"));menu.delete();dir.delete();
 }
 @Test public void navigationTimings(){
  MapleHomeActivity a=launch();long[] times=new long[20];
  for(int n=0;n<times.length;n++){final int slot=n;i.runOnMainSync(()->{long begin=SystemClock.elapsedRealtimeNanos();View root=a.getWindow().getDecorView();find(root,"局域网").performClick();a.onBackPressed();times[slot]=(SystemClock.elapsedRealtimeNanos()-begin)/1000000;});}
  Arrays.sort(times);android.util.Log.i("MapleUX","20 page round trips, main-thread execution medianMs="+times[10]+", p95Ms="+times[18]+"; excludes display/compositor and is NOT game FPS");
  i.runOnMainSync(a::finish);
 }
}
