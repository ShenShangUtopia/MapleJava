package com.maplecraft;

import android.content.*;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import com.tungsten.fcl.setting.*;
import com.tungsten.fclauncher.utils.FCLPath;
import com.tungsten.fclcore.auth.Account;
import com.tungsten.fclcore.auth.offline.OfflineAccount;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class MapleSetupTest {
 private Context context(){return InstrumentationRegistry.getInstrumentation().getTargetContext();}
 private void init()throws Exception{FCLPath.loadPaths(context());ConfigHolder.init();assertTrue(ConfigHolder.isInit());}
 @Test public void offlineIdentityIsDurableAndIdempotent()throws Exception{
  init();Accounts.getAccounts().removeIf(a -> a.getUsername().equals("MapleKeep4") || a.getUsername().equals("MaplePersist4"));Context c=context();SharedPreferences p=c.getSharedPreferences(MapleIntegration.PREFS,0);
  Account keep=Accounts.FACTORY_OFFLINE.create("MapleKeep4",OfflineIdentity.uuid("MapleKeep4"));keep.setPortable(true);Accounts.addAccount(keep);
  int before=Accounts.getAccounts().size();
  p.edit().putString("offline_name","MaplePersist4").putBoolean("pending_offline",true).putString("server","192.168.1.8:25565").putBoolean("pending_server",true).putBoolean("pending_controls",false).commit();
  MapleIntegration.apply(c);Account selected=Accounts.getSelectedAccount();assertTrue(selected instanceof OfflineAccount);assertEquals("MaplePersist4",selected.getUsername());assertEquals(OfflineIdentity.uuid("MaplePersist4"),selected.getUUID());assertTrue(Accounts.getAccounts().contains(keep));assertFalse(p.getBoolean("pending_offline",true));assertFalse(p.getBoolean("pending_server",true));assertEquals(before+1,Accounts.getAccounts().size());
  assertEquals("192.168.1.8:25565",Profiles.getSelectedProfile().getGlobalVersionSetting().getServerIp());
  String raw=new String(Files.readAllBytes(ConfigHolder.CONFIG_PATH),StandardCharsets.UTF_8);Config parsed=Config.fromJson(raw);boolean found=false;
  for(Map<Object,Object> storage:parsed.getAccountStorages())if("MaplePersist4".equals(storage.get("username"))){Account restored=Accounts.FACTORY_OFFLINE.fromStorage(storage);assertEquals(selected.getUUID(),restored.getUUID());found=true;}
  assertTrue("offline account round-trips through saved config",found);assertEquals(selected.getIdentifier(),parsed.getSelectedAccount());
  p.edit().putBoolean("pending_offline",true).commit();MapleIntegration.apply(c);assertEquals(before+1,Accounts.getAccounts().size());assertSame(selected,Accounts.getSelectedAccount());
  assertNotNull(selected.logIn());
 }
 @Test public void invalidPendingOptionDoesNotClearOrPartlyApply()throws Exception{
  init();SharedPreferences p=context().getSharedPreferences(MapleIntegration.PREFS,0);int count=Accounts.getAccounts().size();Account old=Accounts.getSelectedAccount();
  p.edit().putString("offline_name","MapleInvalid4").putBoolean("pending_offline",true).putString("server","host:0").putBoolean("pending_server",true).putBoolean("pending_controls",false).commit();
  try{MapleIntegration.apply(context());fail("bad server must fail validation");}catch(java.io.IOException expected){}
  assertEquals(count,Accounts.getAccounts().size());assertSame(old,Accounts.getSelectedAccount());assertTrue(p.getBoolean("pending_offline",false));assertTrue(p.getBoolean("pending_server",false));assertFalse(p.getBoolean("last_setup_ok",true));
  p.edit().putBoolean("pending_offline",false).putBoolean("pending_server",false).commit();
 }
 @Test public void diagnosticSummaryDoesNotIncludeIdentityOrAddress(){
  SharedPreferences p=context().getSharedPreferences(MapleIntegration.PREFS,0);String[] keys={"offline_name","server","oauth_client_id"};Map<String,String> old=new HashMap<>();for(String k:keys)old.put(k,p.getString(k,null));
  try{p.edit().putString("offline_name","PrivateNickname").putString("server","10.23.45.67:25565").putString("oauth_client_id","secret-client-value").commit();String text=Diagnostics.summary(context());assertFalse(text.contains("PrivateNickname"));assertFalse(text.contains("10.23.45.67"));assertFalse(text.contains("secret-client-value"));assertTrue(text.contains("Java 21"));}
  finally{SharedPreferences.Editor e=p.edit();for(String k:keys)if(old.get(k)==null)e.remove(k);else e.putString(k,old.get(k));e.commit();}
 }
}
