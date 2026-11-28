import com.maplecraft.PageTasks;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
public class PageTasksTest {
 static void ok(boolean value,String name){if(!value)throw new AssertionError(name);}
 public static void main(String[] args)throws Exception {
  try(PageTasks tasks=new PageTasks(Runnable::run)) {
   CountDownLatch started=new CountDownLatch(1),closed=new CountDownLatch(1),newDone=new CountDownLatch(1);AtomicInteger oldCallbacks=new AtomicInteger();
   tasks.start(t->{t.track(()->closed.countDown());started.countDown();Thread.sleep(10000);return "old";},5000,(v,e)->oldCallbacks.incrementAndGet());
   ok(started.await(2,TimeUnit.SECONDS),"task started");tasks.cancel();ok(closed.await(1,TimeUnit.SECONDS),"cancel closes resource");
   tasks.start(t->"new",1000,(v,e)->{ok("new".equals(v)&&e==null,"new task not held by old task");newDone.countDown();});
   ok(newDone.await(2,TimeUnit.SECONDS),"new completion");ok(oldCallbacks.get()==0,"no completion after cancel");
   CountDownLatch timed=new CountDownLatch(1);AtomicReference<Exception> error=new AtomicReference<>();
   tasks.start(t->{Thread.sleep(10000);return "late";},40,(v,e)->{error.set(e);timed.countDown();});
   ok(timed.await(2,TimeUnit.SECONDS)&&error.get() instanceof TimeoutException,"deadline completion");
  }
  BlockingQueue<Runnable> deliveries=new LinkedBlockingQueue<>();
  try(PageTasks tasks=new PageTasks(deliveries::add)) {
   AtomicInteger received=new AtomicInteger();CountDownLatch started=new CountDownLatch(1), release=new CountDownLatch(1);
   tasks.start(t->{started.countDown();while(release.getCount()!=0)try{release.await();}catch(InterruptedException ignored){}return 1;},40,(v,e)->received.incrementAndGet());
   ok(started.await(1,TimeUnit.SECONDS),"timer task started");Runnable expired=deliveries.poll(2,TimeUnit.SECONDS);ok(expired!=null,"timeout posted");tasks.cancel();expired.run();ok(received.get()==0,"departed page suppresses queued timeout");release.countDown();
  }
  completionBeforeUiDelivery();
  System.out.println("PASS cancellation, resource cleanup, deadlines independent of UI delivery, and stale-page suppression");
 }

 private static void completionBeforeUiDelivery() throws Exception {
  BlockingQueue<Runnable> deliveries = new LinkedBlockingQueue<>();
  try (PageTasks tasks = new PageTasks(deliveries::add)) {
   AtomicReference<String> result = new AtomicReference<>();
   AtomicReference<Exception> error = new AtomicReference<>();
   AtomicBoolean releasedWithoutInterrupt = new AtomicBoolean();
   tasks.start(ticket -> {
    ticket.track(() -> releasedWithoutInterrupt.set(!Thread.currentThread().isInterrupted()));
    return "completed";
   }, 500, (value, failure) -> {
    result.set(value);
    error.set(failure);
   });
   Runnable ready = deliveries.poll(2, TimeUnit.SECONDS);
   ok(ready != null, "success posted");
   ok(deliveries.poll(750, TimeUnit.MILLISECONDS) == null, "no timeout posted while success waits in the UI queue");
   ok(!tasks.isBusy() && releasedWithoutInterrupt.get(), "finished worker released resources before UI delivery");
   ready.run();
   ok("completed".equals(result.get()) && error.get() == null, "queued success is delivered after the deadline");

   tasks.start(ticket -> "obsolete", 1000, (value, failure) -> result.set(value));
   Runnable obsolete = deliveries.poll(2, TimeUnit.SECONDS);
   ok(obsolete != null, "second success posted");
   tasks.cancel();
   obsolete.run();
   ok("completed".equals(result.get()), "departed page suppresses queued success");
  }
 }
}
