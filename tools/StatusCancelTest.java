package com.maplecraft;
import java.net.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
public class StatusCancelTest {
 public static void main(String[] args)throws Exception {
  ExecutorService server=Executors.newSingleThreadExecutor();CountDownLatch request=new CountDownLatch(1);AtomicInteger callbacks=new AtomicInteger();
  try(ServerSocket listener=new ServerSocket(0,1,InetAddress.getLoopbackAddress());PageTasks tasks=new PageTasks(Runnable::run)){
   Future<?> remote=server.submit(()->{try(Socket peer=listener.accept()){peer.setSoTimeout(2000);if(peer.getInputStream().read()<0)throw new AssertionError();request.countDown();while(peer.getInputStream().read()!=-1){} }catch(Exception e){throw new RuntimeException(e);}});
   tasks.start(t->MinecraftStatus.query(ServerAddress.parse("127.0.0.1:"+listener.getLocalPort()),t),10000,(v,e)->callbacks.incrementAndGet());
   if(!request.await(2,TimeUnit.SECONDS))throw new AssertionError("request not received");long start=System.nanoTime();tasks.cancel();remote.get(2,TimeUnit.SECONDS);
   if(callbacks.get()!=0)throw new AssertionError("cancelled result delivered");
   System.out.println("PASS stalled server socket released on cancel in "+(System.nanoTime()-start)/1000000+"ms; no stale callback");
  }finally{server.shutdownNow();}
 }
}
