package com.maplecraft;
import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import com.tungsten.fclauncher.utils.FCLPath;
import com.tungsten.fcl.setting.*;
import com.tungsten.fclcore.auth.Account;
import static org.junit.Assert.*;
/** Run as a separate instrumentation invocation after MapleSetupTest. */
@RunWith(AndroidJUnit4.class)
public class MaplePersistenceProbeTest {
 @Test public void reloadsSavedOfflineIdentityInNewProcess()throws Exception{
  Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();FCLPath.loadPaths(c);ConfigHolder.init();
  Account selected=Accounts.getSelectedAccount();assertNotNull(selected);assertEquals("MaplePersist4",selected.getUsername());assertEquals(OfflineIdentity.uuid("MaplePersist4"),selected.getUUID());assertNotNull(selected.logIn());
  assertEquals("192.168.1.8:25565",Profiles.getSelectedProfile().getGlobalVersionSetting().getServerIp());
 }
}
