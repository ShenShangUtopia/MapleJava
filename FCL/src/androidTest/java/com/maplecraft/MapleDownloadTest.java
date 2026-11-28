package com.maplecraft;

import android.app.*;import android.content.*;import android.view.*;import android.widget.*;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.tungsten.fcl.setting.*;
import com.tungsten.fclauncher.utils.FCLPath;
import com.tungsten.fcl.ui.download.DownloadUI;
import org.json.*;import org.junit.*;import org.junit.runner.RunWith;
import java.nio.file.*;import java.util.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class MapleDownloadTest {
 private final Instrumentation i=InstrumentationRegistry.getInstrumentation();
 private View find(View v,String t){if(v instanceof TextView && t.contentEquals(((TextView)v).getText())){View c=v;while(!c.isClickable()&&c.getParent() instanceof View)c=(View)c.getParent();return c.isClickable()?c:v;}if(v instanceof ViewGroup)for(int n=0;n<((ViewGroup)v).getChildCount();n++){View result=find(((ViewGroup)v).getChildAt(n),t);if(result!=null)return result;}return null;}
 @Test public void downloadHubExposesSeparateChannelsAndLocalImport(){MapleHomeActivity a=(MapleHomeActivity)i.startActivitySync(new Intent(i.getTargetContext(),MapleHomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));i.runOnMainSync(()->{find(a.getWindow().getDecorView(),"下载中心").performClick();for(String label:new String[]{"安装游戏版本 · 正式版 / 快照 / 旧版","Modrinth · 整合包搜索与安装","CurseForge · 整合包渠道","从手机文件导入整合包","版本清单来源：自动选择"})assertNotNull(label,find(a.getWindow().getDecorView(),label));a.finish();});}
 @Test public void routesIncludeGameTabZeroAndAllResourceTabs()throws Exception{java.lang.reflect.Method method=DownloadUI.class.getDeclaredMethod("pageIdToTabPosition",int.class);method.setAccessible(true);for(int n=0;n<7;n++)assertEquals(n,method.invoke(null,15010+n));assertEquals(15010,DownloadNavigation.page(-1));assertEquals("aggregate",DownloadNavigation.source("https://invalid"));}
 @Test public void preferencesReachRealConfigAndInvalidValuesStayPending()throws Exception{Context c=i.getTargetContext();FCLPath.loadPaths(c);ConfigHolder.init();SharedPreferences p=c.getSharedPreferences(MapleIntegration.PREFS,0);String oldList=ConfigHolder.config().getVersionListSource(),oldFile=ConfigHolder.config().getFileDownloadSource();
  try{p.edit().putBoolean("pending_offline",false).putBoolean("pending_server",false).putBoolean("pending_controls",false).putBoolean("pending_version_source",true).putBoolean("pending_file_source",true).putString("version_source","OFFICIAL").putString("file_source","MIRROR").commit();MapleIntegration.apply(c);assertEquals("OFFICIAL",ConfigHolder.config().getVersionListSource());assertEquals("MIRROR",ConfigHolder.config().getFileDownloadSource());assertFalse(p.getBoolean("pending_version_source",true));assertFalse(p.getBoolean("pending_file_source",true));
   Config parsed=Config.fromJson(new String(Files.readAllBytes(ConfigHolder.CONFIG_PATH),"UTF-8"));assertEquals("MIRROR",parsed.getFileDownloadSource());p.edit().putBoolean("pending_file_source",true).putString("file_source","bad-source").commit();try{MapleIntegration.apply(c);fail();}catch(java.io.IOException expected){}assertTrue(p.getBoolean("pending_file_source",false));assertEquals("MIRROR",ConfigHolder.config().getFileDownloadSource());
  }finally{p.edit().remove("version_source").remove("file_source").putBoolean("pending_downloads",false).putBoolean("pending_version_source",false).putBoolean("pending_file_source",false).commit();ConfigHolder.config().setVersionListSource(oldList);ConfigHolder.config().setFileDownloadSource(oldFile);ConfigHolder.flushNow();}
 }
 @Test public void changingOneSourcePreservesOtherRealConfig()throws Exception{
  Context c=i.getTargetContext();FCLPath.loadPaths(c);ConfigHolder.init();SharedPreferences p=c.getSharedPreferences(MapleIntegration.PREFS,0);
  String list=ConfigHolder.config().getVersionListSource(),file=ConfigHolder.config().getFileDownloadSource();
  try{
   p.edit().putBoolean("pending_offline",false).putBoolean("pending_controls",false).putBoolean("pending_server",false).putBoolean("pending_downloads",false).putBoolean("pending_file_source",false).putString("file_source","DEFAULT").putString("version_source","OFFICIAL").putBoolean("pending_version_source",true).commit();
   ConfigHolder.config().setFileDownloadSource("MIRROR");MapleIntegration.apply(c);assertEquals("MIRROR",ConfigHolder.config().getFileDownloadSource());assertEquals("OFFICIAL",ConfigHolder.config().getVersionListSource());
   p.edit().putString("version_source","DEFAULT").putString("file_source","OFFICIAL").putBoolean("pending_file_source",true).commit();MapleIntegration.apply(c);assertEquals("OFFICIAL",ConfigHolder.config().getVersionListSource());assertEquals("OFFICIAL",ConfigHolder.config().getFileDownloadSource());
  }finally{p.edit().putBoolean("pending_version_source",false).putBoolean("pending_file_source",false).commit();ConfigHolder.config().setVersionListSource(list);ConfigHolder.config().setFileDownloadSource(file);ConfigHolder.flushNow();}
 }
 @Test public void bundledLayoutsContainMinecraftDefaultMappings()throws Exception{for(String file:new String[]{"4d41504c","4d415044","4d4a354c","4d4a3544"})try(java.io.InputStream in=i.getTargetContext().getAssets().open("controllers/"+file+".json")){
  java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);JSONObject root=new JSONObject(out.toString("UTF-8"));Set<Integer> codes=new HashSet<>();JSONArray groups=root.getJSONArray("viewGroups");for(int g=0;g<groups.length();g++){JSONArray buttons=groups.getJSONObject(g).getJSONObject("viewData").getJSONArray("buttonList");for(int b=0;b<buttons.length();b++){JSONObject events=buttons.getJSONObject(b).getJSONObject("event");for(String e:new String[]{"pressEvent","longPressEvent","clickEvent","doubleClickEvent"}){JSONArray keys=events.getJSONObject(e).getJSONArray("outputKeycodes");for(int k=0;k<keys.length();k++)codes.add(keys.getInt(k));}}}assertTrue(codes.containsAll(Arrays.asList(1000,1002,57,42,18,20,1,16,28,14)));if(file.startsWith("4d4a35"))assertTrue(codes.containsAll(Arrays.asList(29,63)));assertEquals(Integer.valueOf(com.tungsten.fclauncher.bridge.FCLBridge.Button1),FCLInputMouse.left());}
 }
 private static class FCLInputMouse {static Integer left(){return com.tungsten.fcl.control.FCLInput.MOUSE_MAP.get(1000);}}
}
