package com.maplecraft;

import org.junit.Test;
import java.io.*;
import java.net.SocketTimeoutException;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.Assert.*;

public class DnsQueryTest {
    @Test public void callbackThatNeverAnswersIsCancelledAndDoesNotRetainTheWorker() throws Exception {
        ExecutorService worker=Executors.newSingleThreadExecutor();AtomicInteger cancelled=new AtomicInteger();
        try {
            for(int n=0;n<4;n++) worker.submit(()->{
                assertThrows(SocketTimeoutException.class,()->DnsQuery.run(answer->{},cancelled::incrementAndGet,25));
            }).get(1,TimeUnit.SECONDS);
            assertEquals(4,cancelled.get());assertEquals("free",worker.submit(()->"free").get(1,TimeUnit.SECONDS));
        }finally{worker.shutdownNow();}
    }
    @Test public void interruptionCancelsNativeRequestAndPreservesInterrupt() throws Exception {
        CountDownLatch entered=new CountDownLatch(1);AtomicBoolean cancelled=new AtomicBoolean(),interrupted=new AtomicBoolean();
        Thread thread=new Thread(()->{
            assertThrows(InterruptedIOException.class,()->DnsQuery.run(answer->entered.countDown(),()->cancelled.set(true),5000));
            interrupted.set(Thread.currentThread().isInterrupted());
        });
        thread.start();assertTrue(entered.await(1,TimeUnit.SECONDS));thread.interrupt();thread.join(1000);
        assertFalse(thread.isAlive());assertTrue(cancelled.get());assertTrue(interrupted.get());
    }
    @Test public void successErrorAndSynchronousFailureAllReleaseNativeRequest() throws Exception {
        AtomicInteger cancelled=new AtomicInteger();
        assertEquals("ok",DnsQuery.run(a->a.complete("ok"),cancelled::incrementAndGet,100));
        assertThrows(IOException.class,()->DnsQuery.run(a->a.completeExceptionally(new IOException("DNS error")),cancelled::incrementAndGet,100));
        assertThrows(IOException.class,()->DnsQuery.run(a->{throw new IllegalStateException("start failed");},cancelled::incrementAndGet,100));
        assertEquals(3,cancelled.get());
    }
}
