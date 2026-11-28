package com.maplecraft;

import org.junit.Test;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.Assert.*;

public class LegacyDnsTest {
    @Test public void allDroppedServersRespectTheTotalBudget()throws Exception {
        try(DatagramSocket a=new DatagramSocket(0,InetAddress.getLoopbackAddress());DatagramSocket b=new DatagramSocket(0,InetAddress.getLoopbackAddress())) {
            long start=System.nanoTime();assertThrows(SocketTimeoutException.class,()->LegacyDns.query("_minecraft._tcp.play.example",List.of(
                    new InetSocketAddress(InetAddress.getLoopbackAddress(),a.getLocalPort()),new InetSocketAddress(InetAddress.getLoopbackAddress(),b.getLocalPort())),LegacyDns.DIRECT,200));
            double elapsed=(System.nanoTime()-start)/1e6;assertTrue(elapsed>=100);assertTrue(elapsed<1000);
        }
    }
    @Test public void truncatedUdpRetriesTcpWithinTheSameAttemptBudget()throws Exception {
        try(ServerSocket tcp=new ServerSocket(0,1,InetAddress.getLoopbackAddress());DatagramSocket udp=new DatagramSocket(tcp.getLocalPort(),InetAddress.getLoopbackAddress())) {
            var worker=Executors.newSingleThreadExecutor();var task=worker.submit(()->{try {
                udp.setSoTimeout(1500);DatagramPacket request=new DatagramPacket(new byte[4096],4096);udp.receive(request);
                byte[] truncated=Arrays.copyOf(request.getData(),request.getLength());truncated[2]=(byte)0x83;truncated[3]=(byte)0x80;
                udp.send(new DatagramPacket(truncated,truncated.length,request.getSocketAddress()));tcp.setSoTimeout(1500);
                try(Socket peer=tcp.accept()){DataInputStream in=new DataInputStream(peer.getInputStream());byte[] q=new byte[in.readUnsignedShort()];in.readFully(q);byte[] reply=answer(q);DataOutputStream out=new DataOutputStream(peer.getOutputStream());out.writeShort(reply.length);out.write(reply);out.flush();}
            }catch(IOException e){throw new UncheckedIOException(e);}});
            try {
                assertEquals(25570,LegacyDns.query("_minecraft._tcp.play.example",List.of(new InetSocketAddress(InetAddress.getLoopbackAddress(),udp.getLocalPort())),LegacyDns.DIRECT,1000).get(0).port);
                task.get(2,TimeUnit.SECONDS);
            }finally{worker.shutdownNow();}
        }
    }
    @Test public void droppedPrimaryLeavesTimeForTheHealthySecondary()throws Exception {
        try(DatagramSocket dropped=new DatagramSocket(0,InetAddress.getLoopbackAddress());DatagramSocket healthy=new DatagramSocket(0,InetAddress.getLoopbackAddress())) {
            ExecutorService worker=Executors.newSingleThreadExecutor();AtomicInteger secondaryQueries=new AtomicInteger();
            Future<?> responder=worker.submit(()->{try{
                healthy.setSoTimeout(2500);byte[] b=new byte[4096];DatagramPacket q=new DatagramPacket(b,b.length);healthy.receive(q);secondaryQueries.incrementAndGet();
                byte[] response=answer(Arrays.copyOf(b,q.getLength()));healthy.send(new DatagramPacket(response,response.length,q.getSocketAddress()));
            }catch(IOException failure){throw new UncheckedIOException(failure);}});
            long start=System.nanoTime();
            try {
                var records=LegacyDns.query("_minecraft._tcp.play.example",List.of(new InetSocketAddress(InetAddress.getLoopbackAddress(),dropped.getLocalPort()),new InetSocketAddress(InetAddress.getLoopbackAddress(),healthy.getLocalPort())),LegacyDns.DIRECT,600);
                assertEquals("node.example",records.get(0).target);assertEquals(25570,records.get(0).port);assertEquals(1,secondaryQueries.get());
                double elapsed=(System.nanoTime()-start)/1e6;System.out.println("LEGACY_DNS_LOSS_0648 elapsedMs="+elapsed+" secondaryQueries="+secondaryQueries.get());assertTrue(elapsed<1500);
                responder.get(1,TimeUnit.SECONDS);
            }finally{healthy.close();worker.shutdownNow();}
        }
    }
    static byte[] answer(byte[] question)throws IOException {
        question[2]=(byte)0x81;question[3]=(byte)0x80;question[6]=0;question[7]=1;
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();bytes.write(question);DataOutputStream out=new DataOutputStream(bytes);
        out.writeShort(0xc00c);out.writeShort(33);out.writeShort(1);out.writeInt(60);
        ByteArrayOutputStream data=new ByteArrayOutputStream();DataOutputStream rr=new DataOutputStream(data);rr.writeShort(0);rr.writeShort(1);rr.writeShort(25570);
        rr.writeByte(4);rr.writeBytes("node");rr.writeByte(7);rr.writeBytes("example");rr.writeByte(0);
        out.writeShort(data.size());out.write(data.toByteArray());return bytes.toByteArray();
    }
}
