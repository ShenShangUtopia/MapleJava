package com.maplecraft;

import android.content.Intent;
import android.os.*;
import android.view.*;
import android.view.inspector.WindowInspector;
import android.widget.TextView;
import androidx.test.platform.app.InstrumentationRegistry;
import com.tungsten.fcl.R;
import com.tungsten.fcl.activity.*;
import com.tungsten.fcl.setting.*;
import com.tungsten.fclcore.task.*;
import com.tungsten.fclauncher.utils.*;
import org.json.*;
import org.junit.Test;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeNotNull;

/** Host-controlled observation on the unmodified arm64 release APK, never a claim of game rendering success. */
public class ArmTranslationSmokeTest {
    @Test public void hostControlledArm64InstallOrLaunchObservation()throws Exception {
        var i=InstrumentationRegistry.getInstrumentation();var args=InstrumentationRegistry.getArguments();
        String action=args.getString("armSmokeAction"),version=args.getString("gameVersion");assumeNotNull(action,version);
        String label=args.getString("caseLabel","");if(!label.matches("[A-Za-z0-9-]*"))throw new IllegalArgumentException("case label");
        String suffix=version+(label.isEmpty()?"":"-"+label);
        int seconds=Math.max(10,Math.min(300,Integer.parseInt(args.getString("observeSeconds","60"))));
        var c=i.getTargetContext();assertEquals(30,Build.VERSION.SDK_INT);assertEquals(Architecture.ARCH_ARM64,Architecture.getApplicationArchitecture());
        i.startActivitySync(new Intent(c,SplashActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        MainActivity activity=null;long deadline=SystemClock.elapsedRealtime()+90_000;
        while(SystemClock.elapsedRealtime()<deadline){try{activity=MainActivity.getInstance();if(activity!=null&&!activity.isDestroyed())break;}catch(RuntimeException ignored){}Thread.sleep(100);}
        assertNotNull("Complete the real first-run runtime installation before this helper",activity);final MainActivity main=activity;
        boolean[] ready={false};deadline=SystemClock.elapsedRealtime()+15_000;
        while(SystemClock.elapsedRealtime()<deadline){
            i.runOnMainSync(()->{View start=main.findViewById(R.id.start);ready[0]=start!=null&&start.hasOnClickListeners()&&main.hasWindowFocus();});
            if(ready[0])break;Thread.sleep(100);
        }
        assertTrue("Wait for the production start button's posted listener before clicking",ready[0]);
        Profile profile=Profiles.getSelectedProfile();assertNotNull(profile);
        JSONObject proof=new JSONObject().put("action",action).put("minecraftVersion",version).put("api",Build.VERSION.SDK_INT)
                .put("applicationAbi",Architecture.archAsStringAndroid(Architecture.getApplicationArchitecture())).put("nativeLibraryDir",c.getApplicationInfo().nativeLibraryDir)
                .put("hostAbis",new JSONArray(Arrays.asList(Build.SUPPORTED_ABIS))).put("apkPath",c.getApplicationInfo().sourceDir).put("timeMillis",System.currentTimeMillis());
        Path result=c.getExternalFilesDir(null).toPath().resolve("arm-smoke-0648-"+action+"-"+suffix+".json");
        if(action.equals("install")) {
            ConfigHolder.config().setVersionListSource("OFFICIAL");ConfigHolder.config().setFileDownloadSource("OFFICIAL");
            var task=profile.getDependency().gameBuilder().name(version).gameVersion(version).buildAsync();
            CountDownLatch stopped=new CountDownLatch(1);AtomicBoolean success=new AtomicBoolean();List<String> failed=Collections.synchronizedList(new ArrayList<>());
            var executor=task.executor(new TaskListener(){
                @Override public void onFailed(Task<?> t,Throwable error){failed.add(t.getName()+": "+error);}
                @Override public void onStop(boolean ok,TaskExecutor e){success.set(ok);stopped.countDown();}
            });
            Files.write(result,proof.put("state","downloading with production GameBuilder").toString(2).getBytes(UTF_8));
            long start=System.nanoTime();executor.start();boolean ended=stopped.await(20,TimeUnit.MINUTES);
            if(!ended)executor.cancel();
            profile.getRepository().refreshVersions();
            proof.put("finished",ended).put("success",success.get()).put("durationMs",(System.nanoTime()-start)/1e6)
                    .put("failedTasks",new JSONArray(failed)).put("exception",String.valueOf(executor.getException())).put("repositoryHasVersion",profile.getRepository().hasVersion(version));
            Files.write(result,proof.toString(2).getBytes(UTF_8));assertTrue("Game installation failed; see JSON and launcher logs",ended&&success.get());
        }else if(action.equals("launch")) {
            profile.getRepository().refreshVersions();assertTrue(profile.getRepository().hasVersion(version));
            i.runOnMainSync(()->{
                var account=Accounts.FACTORY_OFFLINE.create("MapleSmoke",OfflineIdentity.uuid("MapleSmoke"));account.setPortable(true);Accounts.addAccount(account);Accounts.setSelectedAccount(account);
                profile.setSelectedVersion(version);var settings=profile.getVersionSetting(version);settings.setAutoMemory(false);settings.setMaxMemory(1024);
                String renderer=args.getString("renderer");if(renderer!=null)settings.setRenderer(renderer);
                String javaArgs=args.getString("jvmArgs","");settings.setJavaArgs(javaArgs);proofPut(proof,"extraJvmArgs",javaArgs);
                proofPut(proof,"renderer",settings.getRenderer());
                View start=main.findViewById(R.id.start);assertNotNull(start);assertTrue(start.performClick());
            });
            proof.put("clickedProductionStart",true).put("state","observing game startup");Files.write(result,proof.toString(2).getBytes(UTF_8));
            JSONArray observations=new JSONArray();
            proof.put("observationSeconds",seconds);Files.write(result,proof.toString(2).getBytes(UTF_8));
            for(int n=0;n<seconds;n++){
                Thread.sleep(1000);List<String> text=new ArrayList<>();
                i.runOnMainSync(()->{for(View root:WindowInspector.getGlobalWindowViews())collect(root,text);});
                if(n%5==0)observations.put(new JSONObject().put("second",n+1).put("runningSession",JVMActivity.hasRunningSession()).put("visibleText",new JSONArray(text)));
                if(n==29||n==seconds-1){var bitmap=i.getUiAutomation().takeScreenshot();if(bitmap!=null){try(var out=Files.newOutputStream(c.getExternalFilesDir(null).toPath().resolve("arm-smoke-0648-"+suffix+"-"+(n+1)+"s.png"))){bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);}finally{bitmap.recycle();}}}
            }
            proof.put("observations",observations).put("runningSessionAfterObservation",JVMActivity.hasRunningSession()).put("state","observation complete; rendering assessed separately using logs/screenshots");
            Files.write(result,proof.toString(2).getBytes(UTF_8));
        }else throw new IllegalArgumentException(action);
    }
    private static void proofPut(JSONObject proof,String key,Object value){try{proof.put(key,value);}catch(JSONException e){throw new AssertionError(e);}}
    private static void collect(View view,List<String> values){if(!view.isShown()||values.size()>=35)return;if(view instanceof TextView){String text=((TextView)view).getText().toString();if(!text.isBlank())values.add(text.substring(0,Math.min(700,text.length())));}if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int n=0;n<group.getChildCount();n++)collect(group.getChildAt(n),values);}}
}
