package com.maplecraft;

import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

public class LegacyDnsDeviceTest {
    @Test public void api28RealDomainUsesLegacyGetAllByName()throws Exception {
        assumeTrue(android.os.Build.VERSION.SDK_INT<=28);
        var c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        var addresses=new ServerResolver(new AndroidServerDns(c)).addresses("hypixel.net",null);
        assertTrue(addresses.length>0);org.json.JSONArray values=new org.json.JSONArray();for(InetAddress address:addresses)values.put(address.getHostAddress());
        JSONObject proof=new JSONObject().put("api",android.os.Build.VERSION.SDK_INT).put("backend","Network.getAllByName").put("domain","hypixel.net").put("addresses",values);
        Files.write(c.getExternalFilesDir(null).toPath().resolve("legacy-addresses-0648.json"),proof.toString(2).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
    @Test public void api28DroppedPrimaryDoesNotStarveSecondary()throws Exception {
        assumeTrue(android.os.Build.VERSION.SDK_INT<=28);
        try(DatagramSocket dropped=new DatagramSocket(0,InetAddress.getByName("127.0.0.1"));DatagramSocket healthy=new DatagramSocket(0,InetAddress.getByName("127.0.0.1"))) {
            ExecutorService worker=Executors.newSingleThreadExecutor();Future<?> reply=worker.submit(()->{try {
                healthy.setSoTimeout(2500);DatagramPacket q=new DatagramPacket(new byte[4096],4096);healthy.receive(q);byte[] response=answer(Arrays.copyOf(q.getData(),q.getLength()));healthy.send(new DatagramPacket(response,response.length,q.getSocketAddress()));
            }catch(IOException e){throw new UncheckedIOException(e);}});
            try {
                long start=System.nanoTime();var result=LegacyDns.query("_minecraft._tcp.play.example",List.of(
                        new InetSocketAddress("127.0.0.1",dropped.getLocalPort()),new InetSocketAddress("127.0.0.1",healthy.getLocalPort())),LegacyDns.DIRECT,1500);
                double millis=(System.nanoTime()-start)/1e6;assertEquals("node.example",result.get(0).target);assertEquals(25570,result.get(0).port);assertTrue(millis<2500);reply.get(1,TimeUnit.SECONDS);
                var c=InstrumentationRegistry.getInstrumentation().getTargetContext();var dns=new AndroidServerDns(c);
                assertTrue(dns.addresses("localhost")[0].isLoopbackAddress());assertEquals(16,dns.addresses("::1")[0].getAddress().length);
                JSONObject proof=new JSONObject().put("api",android.os.Build.VERSION.SDK_INT).put("primary","UDP deliberately dropped").put("secondary","node.example:25570")
                        .put("elapsedMs",millis).put("budgetMs",1500).put("legacyGetAllByNameIpv4Ipv6",true);
                Files.write(c.getExternalFilesDir(null).toPath().resolve("legacy-dns-0648.json"),proof.toString(2).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }finally{healthy.close();worker.shutdownNow();}
        }
    }
    private static byte[] answer(byte[] q)throws IOException {
        q[2]=(byte)0x81;q[3]=(byte)0x80;q[6]=0;q[7]=1;ByteArrayOutputStream bytes=new ByteArrayOutputStream();bytes.write(q);DataOutputStream out=new DataOutputStream(bytes);
        out.writeShort(0xc00c);out.writeShort(33);out.writeShort(1);out.writeInt(60);out.writeShort(20);out.writeShort(0);out.writeShort(1);out.writeShort(25570);
        out.writeByte(4);out.writeBytes("node");out.writeByte(7);out.writeBytes("example");out.writeByte(0);return bytes.toByteArray();
    }
}
