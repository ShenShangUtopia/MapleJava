package com.maplecraft;

import org.junit.Test;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.logging.*;
import static org.junit.Assert.*;

public class ServerResolverAuditTest {
    private ThreadPoolExecutor pool(){return new ThreadPoolExecutor(2,2,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(1));}
    private static void stall(CountDownLatch release){while(release.getCount()>0)try{release.await();}catch(InterruptedException ignored){}}
    @Test public void twoUninterruptibleAddressQueriesCannotStarveSrv()throws Exception {
        var srv=pool();var addresses=pool();var callers=Executors.newFixedThreadPool(2);CountDownLatch entered=new CountDownLatch(2),release=new CountDownLatch(1);
        var dns=new ServerResolver.Dns(){
            public List<ServerResolver.Srv> srv(String q){return List.of(new ServerResolver.Srv(0,1,25570,"node.example"));}
            public InetAddress[] addresses(String h){entered.countDown();stall(release);return new InetAddress[0];}
        };
        var resolver=new ServerResolver(dns,n->0,500,80,srv,addresses);
        try {
            List<Future<?>> pending=new ArrayList<>();for(int n=0;n<2;n++)pending.add(callers.submit(()->assertThrows(SocketTimeoutException.class,()->resolver.addresses("stalled.example",null))));
            assertTrue(entered.await(1,TimeUnit.SECONDS));for(var task:pending)task.get(1,TimeUnit.SECONDS);
            assertEquals(2,addresses.getActiveCount());assertEquals("node.example:25570",resolver.launchAddress("play.example"));
        }finally{release.countDown();callers.shutdownNow();srv.shutdownNow();addresses.shutdownNow();}
    }
    @Test public void saturatedSrvQueueFallsBackImmediatelyWithoutThrowingBusy()throws Exception {
        var srv=pool();var addresses=pool();var callers=Executors.newFixedThreadPool(3);CountDownLatch entered=new CountDownLatch(2),release=new CountDownLatch(1);
        var dns=new ServerResolver.Dns(){
            public List<ServerResolver.Srv> srv(String q){entered.countDown();stall(release);return List.of();}
            public InetAddress[] addresses(String h)throws IOException{return new InetAddress[]{InetAddress.getByAddress(new byte[]{127,0,0,1})};}
        };
        var resolver=new ServerResolver(dns,n->0,3000,100,srv,addresses);List<Future<?>> tasks=new ArrayList<>();
        try {
            for(int n=0;n<2;n++)tasks.add(callers.submit(()->{try{return resolver.launchAddress("slow.example");}catch(IOException e){throw new UncheckedIOException(e);}}));
            assertTrue(entered.await(1,TimeUnit.SECONDS));tasks.add(callers.submit(()->{try{return resolver.launchAddress("queued.example");}catch(IOException e){throw new UncheckedIOException(e);}}));
            long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(1);while(srv.getQueue().isEmpty()&&System.nanoTime()<until)Thread.yield();assertEquals(1,srv.getQueue().size());
            long start=System.nanoTime();assertEquals("busy.example:25565",resolver.launchAddress("busy.example"));
            assertTrue(System.nanoTime()-start<TimeUnit.MILLISECONDS.toNanos(500));assertEquals(1,resolver.addresses("still-available.example",null).length);
        }finally{release.countDown();for(var task:tasks)task.get(2,TimeUnit.SECONDS);callers.shutdownNow();srv.shutdownNow();addresses.shutdownNow();}
    }
    @Test public void ipTargetsAndTruncationAreVisibleInDiagnostics()throws Exception {
        List<String> logs=new ArrayList<>();Logger logger=Logger.getLogger(ServerResolver.class.getName());Handler h=new Handler(){public void publish(LogRecord r){logs.add(r.getMessage());}public void flush(){}public void close(){}};logger.addHandler(h);
        AtomicReference<List<ServerResolver.Srv>> records=new AtomicReference<>(List.of(new ServerResolver.Srv(0,0,1234,"192.0.2.1"),new ServerResolver.Srv(0,0,1235,"2001:db8::1")));
        var dns=new ServerResolver.Dns(){public List<ServerResolver.Srv> srv(String q){return records.get();}public InetAddress[] addresses(String h){return new InetAddress[0];}};
        try {
            var r=new ServerResolver(dns);assertEquals("no usable SRV (ip target)",r.targets(ServerAddress.parse("play.example"),null).outcome);
            List<ServerResolver.Srv> many=new ArrayList<>();for(int n=0;n<140;n++)many.add(new ServerResolver.Srv(0,1,25565,"n"+n+".example"));records.set(many);
            assertEquals(32,r.targets(ServerAddress.parse("many.example"),null).entries.size());
            records.set(List.of());assertEquals("fallback.example:25565",r.launchAddress("fallback.example"));
            assertTrue(logs.stream().anyMatch(v->v.contains("play.example")&&v.contains("IP target")));
            assertTrue(logs.stream().anyMatch(v->v.contains("many.example")&&v.contains("140")));
            assertTrue(logs.stream().anyMatch(v->v.contains("fallback.example")&&v.contains("no SRV")));
        }finally{logger.removeHandler(h);}
    }
}
