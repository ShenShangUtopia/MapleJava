package com.maplecraft;

import android.app.*;
import android.content.*;
import android.os.Bundle;
import android.view.*;
import android.view.inspector.WindowInspector;
import android.widget.*;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import java.lang.reflect.Method;
import java.util.*;
import static org.junit.Assert.*;

public class FriendSrvUiTest {
    @Test public void realFriendEditorPreservesSrvAndRejectsDefaultPortDuplicateInBothDirections()throws Exception {
        var i=InstrumentationRegistry.getInstrumentation();var c=i.getTargetContext();
        var prefs=c.getSharedPreferences("maple_friends",0);String original=prefs.getString("server_bookmarks",null);
        prefs.edit().remove("server_bookmarks").commit();
        MapleHomeActivity activity=(MapleHomeActivity)i.startActivitySync(new Intent(c,MapleHomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            i.runOnMainSync(()->open(activity,null,"one","Example.org"));
            i.runOnMainSync(()->button("保存").performClick());
            var saved=ServerBookmarks.list(prefs);assertEquals(1,saved.size());assertEquals("example.org",saved.get(0).address);assertTrue(ServerAddress.parse(saved.get(0).address).usesSrv());
            i.runOnMainSync(()->open(activity,null,"two","example.org:25565"));
            i.runOnMainSync(()->button("保存").performClick());
            i.runOnMainSync(()->{assertNotNull(addressInput().getError());button("取消").performClick();});
            assertEquals(1,ServerBookmarks.list(prefs).size());
            i.runOnMainSync(()->open(activity,ServerBookmarks.list(prefs).get(0),"edited","example.org"));
            i.runOnMainSync(()->button("保存").performClick());
            assertEquals("edited",ServerBookmarks.list(prefs).get(0).name);assertEquals("example.org",ServerBookmarks.list(prefs).get(0).address);
            prefs.edit().putString("server_bookmarks","[{\"name\":\"legacy\",\"address\":\"example.org:25565\"}]").commit();
            i.runOnMainSync(()->open(activity,null,"three","example.org"));
            i.runOnMainSync(()->button("保存").performClick());
            i.runOnMainSync(()->{assertNotNull(addressInput().getError());button("取消").performClick();});
            assertEquals("example.org:25565",ServerBookmarks.list(prefs).get(0).address);
            assertFalse(ServerBookmarks.duplicateFriend(ServerBookmarks.list(prefs),ServerAddress.parse("example.org:25566"),null));
            assertFalse(ServerBookmarks.duplicateFriend(ServerBookmarks.list(prefs),ServerAddress.parse("other.example.org"),null));
        }finally{
            i.runOnMainSync(activity::finish);i.waitForIdleSync();
            if(original==null)prefs.edit().remove("server_bookmarks").commit();else prefs.edit().putString("server_bookmarks",original).commit();
        }
    }
    private void open(MapleHomeActivity activity,ServerBookmarks.Entry existing,String name,String endpoint) {
        try {
            Bundle draft=new Bundle();draft.putString("name",name);draft.putString("address",endpoint);
            Method method=MapleHomeActivity.class.getDeclaredMethod("editFriend",ServerBookmarks.Entry.class,Bundle.class);method.setAccessible(true);method.invoke(activity,existing,draft);
        }catch(ReflectiveOperationException e){throw new AssertionError(e);}
    }
    private static View find(View view,java.util.function.Predicate<View> test){
        if(test.test(view))return view;if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int n=0;n<group.getChildCount();n++){View found=find(group.getChildAt(n),test);if(found!=null)return found;}}return null;
    }
    private static View global(java.util.function.Predicate<View> test){for(View root:WindowInspector.getGlobalWindowViews()){View found=find(root,test);if(found!=null)return found;}throw new AssertionError("Missing editor control");}
    private static Button button(String label){return (Button)global(v->v instanceof Button&&label.contentEquals(((Button)v).getText()));}
    private static EditText addressInput(){return (EditText)global(v->v instanceof EditText&&((EditText)v).getText().toString().startsWith("example.org"));}
}
