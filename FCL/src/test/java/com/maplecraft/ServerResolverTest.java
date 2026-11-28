package com.maplecraft;

import org.junit.Test;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.Assert.*;

public class ServerResolverTest {
    private static class Fake implements ServerResolver.Dns {
        List<ServerResolver.Srv> records=List.of();String question,host;
        public List<ServerResolver.Srv> srv(String q)throws IOException{question=q;return records;}
        public InetAddress[] addresses(String h)throws IOException{host=h;return new InetAddress[]{InetAddress.getByAddress(new byte[]{127,0,0,1})};}
    }
    private ServerResolver r(Fake f){return new ServerResolver(f,n->0,100,1000);}
    private ServerResolver.Srv rr(int p,int w,int port,String host){return new ServerResolver.Srv(p,w,port,host);}

    @Test public void implicitDomainResolvesServiceAndLaunchDestination()throws Exception {
        Fake f=new Fake();f.records=List.of(rr(0,1,25570,"node.example."));
        assertEquals("node.example:25570",r(f).launchAddress("Play.Example"));assertEquals("_minecraft._tcp.play.example",f.question);
        assertEquals("node.example:25570",r(f).launchAddress(ServerAddress.parse("play.example").inputString()));
    }
    @Test public void noRecordOrDnsFailureFallsBackToOriginalAaaaAndDefaultPort()throws Exception {
        Fake f=new Fake();var resolver=r(f);var result=resolver.targets(ServerAddress.parse("play.example"),null);
        assertFalse(result.srv);assertEquals("play.example:25565",result.entries.get(0).toString());
        resolver.addresses(result.entries.get(0).host,null);assertEquals("play.example",f.host);
        Fake failed=new Fake(){public List<ServerResolver.Srv> srv(String q)throws IOException{throw new UnknownHostException(q);}};
        assertEquals("play.example:25565",r(failed).launchAddress("play.example"));
    }
    @Test public void nonReplyingDnsCannotBlockPastTheDeadline()throws Exception {
        CountDownLatch release=new CountDownLatch(1);
        Fake f=new Fake(){public List<ServerResolver.Srv> srv(String q){while(release.getCount()>0)try{release.await();}catch(InterruptedException ignored){}return List.of();}};
        long start=System.nanoTime();
        try {var resolver=new ServerResolver(f,n->0,40,1000);var result=resolver.targets(ServerAddress.parse("slow.example"),null);
            assertEquals("SRV timeout",result.outcome);assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start)<1500);
            assertEquals(1,resolver.addresses("slow.example",null).length);
        }finally{release.countDown();}
    }
    @Test public void explicitPortsAndNumericIpv4Ipv6NeverUseSrv()throws Exception {
        Fake f=new Fake();var resolver=r(f);
        for(String value:List.of("play.example:25565","play.example:25000","127.0.0.1","[::1]","[2001:db8::1]:25570","localhost"))
            assertFalse(resolver.targets(ServerAddress.parse(value),null).srv);
        assertNull(f.question);assertEquals(16,resolver.addresses("::1",null)[0].getAddress().length);
    }
    @Test public void aaaaOnlyTargetAndInternationalizedDomainAreSupported()throws Exception {
        Fake f=new Fake(){public InetAddress[] addresses(String h)throws IOException{return new InetAddress[]{InetAddress.getByName("2001:db8::64")};}};
        f.records=List.of(rr(0,0,25580,"v6.example"));var resolver=r(f);
        var target=resolver.targets(ServerAddress.parse("bücher.example."),null).entries.get(0);
        assertEquals("_minecraft._tcp.xn--bcher-kva.example",f.question);assertEquals(25580,target.port);
        assertEquals(16,resolver.addresses(target.host,null)[0].getAddress().length);
    }
    @Test public void priorityTakesPrecedenceOverWeight() {
        var list=ServerResolver.order(List.of(rr(50,65535,1,"last"),rr(0,0,2,"first"),rr(5,1,3,"second")),n->n-1);
        assertEquals(List.of("first","second","last"),list.stream().map(v->v.target).toList());
    }
    @Test public void weightedDrawsCoverZeroWeightAndBoundaries() {
        var records=List.of(rr(1,1,1,"one"),rr(1,3,2,"three"),rr(1,0,3,"zero"));
        assertEquals("zero",ServerResolver.order(records,n->0).get(0).target);
        assertEquals("one",ServerResolver.order(records,n->Math.min(1,n-1)).get(0).target);
        assertEquals("three",ServerResolver.order(records,n->n-1).get(0).target);
        var zero=List.of(rr(0,0,1,"a"),rr(0,0,2,"b"),rr(0,0,3,"c"));
        var ordered=ServerResolver.order(zero,n->n-1);assertEquals("c",ordered.get(0).target);assertEquals(3,new HashSet<>(ordered).size());
    }
    @Test public void malformedRecordsAreSkippedAndDotExplicitlyDisablesService()throws Exception {
        Fake f=new Fake();f.records=List.of(rr(0,0,0,"bad.example"),rr(-1,1,25565,"bad.example"),rr(0,0,25565,"../bad"));
        assertFalse(r(f).targets(ServerAddress.parse("play.example"),null).srv);
        f.records=List.of(rr(0,0,25565,"."));assertThrows(UnknownHostException.class,()->r(f).launchAddress("play.example"));
    }
    @Test public void persistenceDistinguishesOmittedDomainPortButKeepsIpv6Aliases() {
        var implicit=ServerAddress.parse("Play.Example");var explicit=ServerAddress.parse("play.example:25565");
        assertEquals("play.example",implicit.inputString());assertEquals("play.example:25565",explicit.inputString());assertNotEquals(implicit,explicit);
        assertEquals(implicit,ServerAddress.parse(implicit.inputString()));assertEquals(ServerAddress.parse("[::1]"),ServerAddress.parse("[0:0:0:0:0:0:0:1]:25565"));
    }
    @Test public void cancellationAndSlowAddressLookupAreBounded()throws Exception {
        PageTasks.Ticket t=new PageTasks.Ticket();t.close();Fake f=new Fake();
        assertThrows(InterruptedIOException.class,()->r(f).targets(ServerAddress.parse("play.example"),t));assertNull(f.question);
        Fake slow=new Fake(){public InetAddress[] addresses(String h)throws IOException{try{Thread.sleep(5000);}catch(InterruptedException e){throw new InterruptedIOException();}return null;}};
        assertThrows(SocketTimeoutException.class,()->new ServerResolver(slow,n->0,50,40).addresses("slow.example",null));
    }
}
