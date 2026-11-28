package com.maplecraft;

import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.json.*;
import java.net.*;
import java.nio.file.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeNotNull;

public class SrvDeviceTest {
    @Test public void savedOmittedPortAndExplicitPortRemainDifferent()throws Exception {
        var c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        String storage="srv-bookmarks-"+System.nanoTime();var prefs=c.getSharedPreferences(storage,0);
        try {
            ServerBookmarks.save(prefs,"SRV","play.example");ServerBookmarks.save(prefs,"Direct","play.example:25565");
            var list=ServerBookmarks.list(prefs);assertEquals(2,list.size());
            assertEquals("play.example:25565",list.get(0).address);assertEquals("play.example",list.get(1).address);
            assertTrue(ServerAddress.parse(list.get(1).address).usesSrv());assertFalse(ServerAddress.parse(list.get(0).address).usesSrv());
        }finally{c.deleteSharedPreferences(storage);}
    }
    @Test public void publicSrvIsResolvedThroughTheDeviceNetwork()throws Exception {
        String name=InstrumentationRegistry.getArguments().getString("publicSrv");assumeNotNull(name);
        var c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        var dns=new AndroidServerDns(c);var resolver=new ServerResolver(dns);
        var records=dns.srv("_minecraft._tcp."+name);
        assertFalse("public domain must actually have SRV",records.isEmpty());
        JSONArray raw=new JSONArray();for(var r:records)raw.put(new JSONObject().put("priority",r.priority).put("weight",r.weight).put("port",r.port).put("target",r.target));
        var result=resolver.targets(ServerAddress.parse(name),null);assertTrue(result.srv);
        var target=result.entries.get(0);JSONArray ips=new JSONArray();for(InetAddress ip:resolver.addresses(target.host,null))ips.put(ip.getHostAddress());
        JSONObject proof=new JSONObject().put("domain",name).put("records",raw).put("selected",target.toString()).put("addresses",ips)
                .put("api",android.os.Build.VERSION.SDK_INT).put("timeMillis",System.currentTimeMillis()).put("resolver",android.os.Build.VERSION.SDK_INT>=29
                        ?"Android active network DnsResolver.rawQuery/query":"Android configured network DNS UDP/TCP and Network.getAllByName");
        Files.write(c.getExternalFilesDir(null).toPath().resolve("srv-public-0646.json"),proof.toString(2).getBytes(UTF_8));
        System.out.println(proof.toString());
    }
}
