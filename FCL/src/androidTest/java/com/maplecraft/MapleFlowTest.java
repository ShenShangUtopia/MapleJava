package com.maplecraft;
import android.app.Instrumentation;
import android.content.*;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
@RunWith(AndroidJUnit4.class)
public class MapleFlowTest {
 @Test public void identityAndBookmarks() throws Exception {
  assertEquals("b50ad385-829d-3141-a216-7e7d7539ba7f", OfflineIdentity.uuid("Notch").toString());
  assertEquals(OfflineIdentity.uuid("MaplePlayer"), OfflineIdentity.uuid("MaplePlayer"));
  try { OfflineIdentity.name("中文"); fail(); } catch (IllegalArgumentException expected) { }
  assertNotNull(LanRoom.parse("[MOTD]测试房间[/MOTD][AD]25565[/AD]",java.net.InetAddress.getByName("192.168.1.2")));
  assertNull(LanRoom.parse("[MOTD]x[/MOTD][AD]99999[/AD]",java.net.InetAddress.getByName("192.168.1.2")));
  assertNull(LanRoom.parse("[MOTD]x[/MOTD][AD]25565[/AD]",java.net.InetAddress.getByName("8.8.8.8")));
  Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
  SharedPreferences p=c.getSharedPreferences("maple_test",0);p.edit().clear().commit();
  for(int i=0;i<15;i++) ServerBookmarks.save(p,"test"+i,"192.168.1.2:"+(25565+i));
  assertEquals(12,ServerBookmarks.list(p).size());
  ServerBookmarks.save(p,"renamed","192.168.1.2:25579");
  assertEquals(12,ServerBookmarks.list(p).size());assertEquals("renamed",ServerBookmarks.list(p).get(0).name);
  p.edit().clear().commit();
 }
 @Test public void malformedBookmarkDoesNotHideLaterBookmarks() throws Exception {
  Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
  SharedPreferences prefs = context.getSharedPreferences("maple_bookmark_recovery_test", Context.MODE_PRIVATE);
  try {
   prefs.edit().putString("server_bookmarks", "[{\"name\":\"First\",\"address\":\"localhost\"},"
     + "{\"name\":\"Malformed\",\"address\":\"2001:::1\"},"
     + "{\"name\":\"Last\",\"address\":\"[::1]:25566\"}]").commit();
   assertEquals(2, ServerBookmarks.list(prefs).size());
   assertEquals("[::1]:25566", ServerBookmarks.list(prefs).get(1).address);
   ServerBookmarks.save(prefs, "New", "server.example");
   assertEquals(3, ServerBookmarks.list(prefs).size());
   assertEquals("Last", ServerBookmarks.list(prefs).get(2).name);
  } finally {
   prefs.edit().clear().commit();
  }
 }
 @Test public void homeAndOfflinePage() {
  Instrumentation i=InstrumentationRegistry.getInstrumentation();
  Intent intent=new Intent(i.getTargetContext(),MapleHomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
  MapleHomeActivity a=(MapleHomeActivity)i.startActivitySync(intent);
  i.runOnMainSync(()->{View b=find(a.getWindow().getDecorView(),"局域网");assertNotNull(b);b.performClick();assertNotNull(find(a.getWindow().getDecorView(),"保存账号和局域网地址"));a.finish();});
 }
 @Test public void homeStartsGuidedPlayInsteadOfOpeningTheLibrary() {
  Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
  Intent homeIntent = new Intent(instrumentation.getTargetContext(), MapleHomeActivity.class)
      .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
  MapleHomeActivity home = (MapleHomeActivity) instrumentation.startActivitySync(homeIntent);
  java.util.concurrent.atomic.AtomicReference<Intent> received = new java.util.concurrent.atomic.AtomicReference<>();
  Instrumentation.ActivityMonitor monitor = new Instrumentation.ActivityMonitor() {
   @Override public Instrumentation.ActivityResult onStartActivity(Intent started) {
    if (started.getComponent() == null || !started.getComponent().getClassName()
        .equals(com.tungsten.fcl.activity.SplashActivity.class.getName())) return null;
    received.set(started);
    return new Instrumentation.ActivityResult(android.app.Activity.RESULT_CANCELED, null);
   }
  };
  instrumentation.addMonitor(monitor);
  try {
   instrumentation.runOnMainSync(() -> {
    View root = home.getWindow().getDecorView();
    assertNotNull(find(root, "游戏库"));
    View play = find(root, "开始游戏");
    assertNotNull(play);
    play.performClick();
   });
   assertNotNull(received.get());
   assertTrue(received.get().getBooleanExtra(MapleHomeActivity.EXTRA_PLAY, false));
   assertEquals(0, received.get().getIntExtra("maple_page", -1));
  } finally {
   instrumentation.removeMonitor(monitor);
   instrumentation.runOnMainSync(home::finish);
  }
 }
 @Test public void launchProgressOnlyCountsCompletedPlannedStagesOnce() {
  Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
  Intent homeIntent = new Intent(instrumentation.getTargetContext(), MapleHomeActivity.class)
      .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
  MapleHomeActivity home = (MapleHomeActivity) instrumentation.startActivitySync(homeIntent);
  java.util.concurrent.atomic.AtomicReference<com.tungsten.fcl.ui.TaskDialog> activeDialog =
      new java.util.concurrent.atomic.AtomicReference<>();
  try {
   instrumentation.runOnMainSync(() -> {
    // TaskDialog 依赖 FCL 主题；正式流程由 FCLActivity 初始化，单独跑此用例时需自行初始化
    com.tungsten.fcllibrary.component.theme.ThemeEngine.INSTANCE.setupThemeEngine(home);
    com.tungsten.fcl.ui.TaskDialog dialog = new com.tungsten.fcl.ui.TaskDialog(
        home, com.tungsten.fcl.util.TaskCancellationAction.NORMAL);
    activeDialog.set(dialog);
    dialog.setStages(java.util.List.of("launch.state.version", "launch.state.java"));
    dialog.show();
    android.widget.ProgressBar meter = dialog.findViewById(com.tungsten.fcl.R.id.stage_progress);
    assertEquals(2, meter.getMax());
    assertEquals(0, meter.getProgress());
    dialog.beginStage("launch.state.version");
    dialog.failStage("launch.state.java");
    dialog.succeedStage("launch.state.dependencies");
   });
   activeDialog.get().succeedStage("launch.state.version");
   activeDialog.get().succeedStage("launch.state.version");
   instrumentation.waitForIdleSync();
   instrumentation.runOnMainSync(() -> {
    android.widget.ProgressBar meter =
        activeDialog.get().findViewById(com.tungsten.fcl.R.id.stage_progress);
    assertEquals(1, meter.getProgress());
    activeDialog.get().succeedStage("launch.state.java");
    activeDialog.get().dismiss();
    assertEquals(2, meter.getProgress());
    TextView label = activeDialog.get().findViewById(com.tungsten.fcl.R.id.stage_progress_label);
    assertEquals(home.getString(com.tungsten.fcl.R.string.maple_launch_progress, 2, 2),
        label.getText().toString());
   });
  } finally {
   instrumentation.runOnMainSync(() -> {
    if (activeDialog.get() != null) activeDialog.get().dismiss();
    home.finish();
   });
  }
 }
 @Test public void absentAndEmptyFriendExtrasLeaveOrdinaryNavigation() {
  Intent ordinary = new Intent();
  assertNull(FriendJoinRequest.tokenFrom(ordinary));
  ordinary.putExtra(FriendJoinRequest.EXTRA_TOKEN, (String) null);
  assertTrue(ordinary.hasExtra(FriendJoinRequest.EXTRA_TOKEN));
  assertNull(FriendJoinRequest.tokenFrom(ordinary));
  ordinary.putExtra(FriendJoinRequest.EXTRA_TOKEN, " ");
  assertNull(FriendJoinRequest.tokenFrom(ordinary));
  String token = FriendJoinRequest.create(ServerAddress.parse("127.0.0.1:25565"));
  Intent join = new Intent().putExtra(FriendJoinRequest.EXTRA_TOKEN, token);
  assertEquals(token, FriendJoinRequest.tokenFrom(join));
  assertNotNull(FriendJoinRequest.take(FriendJoinRequest.tokenFrom(join)));
  assertNull(FriendJoinRequest.take(token));
 }
 private View find(View v,String t){if(v instanceof TextView && t.contentEquals(((TextView)v).getText())){View c=v;while(!c.isClickable()&&c.getParent() instanceof View)c=(View)c.getParent();return c.isClickable()?c:v;}if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int n=0;n<g.getChildCount();n++){View r=find(g.getChildAt(n),t);if(r!=null)return r;}}return null;}
}
