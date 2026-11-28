package com.maplecraft;

import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.BiConsumer;

/** Bounded background work: a departed page never receives a stale completion. */
public final class PageTasks implements AutoCloseable {
    public interface Work<T> { T run(Ticket ticket) throws Exception; }
    public static final class Ticket implements AutoCloseable {
        private volatile boolean cancelled, finished;
        private volatile Future<?> worker, timer;
        private final ConcurrentLinkedQueue<AutoCloseable> resources = new ConcurrentLinkedQueue<>();
        public void check() throws InterruptedException { if (cancelled || finished || Thread.currentThread().isInterrupted()) throw new InterruptedException("操作已取消"); }
        public <T extends AutoCloseable> T track(T resource) throws InterruptedException {
            resources.add(resource);
            if (cancelled || finished) { closeResources(); check(); }
            return resource;
        }
        private void closeResources() { AutoCloseable c; while ((c = resources.poll()) != null) try { c.close(); } catch (Exception ignored) { } }
        private void finish() {
            finished = true;
            if (timer != null) timer.cancel(false);
            closeResources();
        }
        @Override public void close() {
            cancelled = true;
            if (worker != null) worker.cancel(true);
            finish();
        }
    }
    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(2, 2, 15, TimeUnit.SECONDS, new ArrayBlockingQueue<>(2), r -> { Thread t = new Thread(r, "maple-background"); t.setDaemon(true); return t; }, new ThreadPoolExecutor.AbortPolicy());
    private final ScheduledThreadPoolExecutor clock = new ScheduledThreadPoolExecutor(1, r -> { Thread t = new Thread(r, "maple-deadline"); t.setDaemon(true); return t; });
    private final AtomicReference<Ticket> active = new AtomicReference<>();
    private final java.util.concurrent.atomic.AtomicLong epoch = new java.util.concurrent.atomic.AtomicLong();
    private final Executor delivery;
    public PageTasks(Executor delivery) { this.delivery = delivery; workers.allowCoreThreadTimeOut(true); clock.setRemoveOnCancelPolicy(true); }
    public boolean isBusy() { return active.get() != null; }
    public <T> void start(Work<T> work, long timeoutMs, BiConsumer<T, Exception> complete) {
        cancel(); long generation = epoch.get(); Ticket ticket = new Ticket(); active.set(ticket);
        ticket.timer = clock.schedule(() -> {
            if (active.compareAndSet(ticket, null)) { ticket.close(); delivery.execute(() -> { if (epoch.get() == generation) complete.accept(null, new TimeoutException("等待超时，请检查网络后重试")); }); }
        }, timeoutMs, TimeUnit.MILLISECONDS);
        try {
            ticket.worker = workers.submit(() -> {
                T value = null; Exception failure = null;
                // 也接住 Error（如类初始化失败的 ExceptionInInitializerError），否则会逃出工作线程直接杀进程
                try { ticket.check(); value = work.run(ticket); ticket.check(); }
                catch (Exception e) { failure = e; }
                catch (Throwable e) { failure = new Exception("内部错误：" + e, e); }
                if (active.compareAndSet(ticket, null)) {
                    // Finish against the deadline before waiting for the UI queue.
                    ticket.finish();
                    T result = value;
                    Exception error = failure;
                    delivery.execute(() -> {
                        if (epoch.get() == generation) complete.accept(result, error);
                    });
                }
            });
            if (ticket.cancelled) ticket.worker.cancel(true);
        } catch (RejectedExecutionException e) {
            if (active.compareAndSet(ticket, null)) { ticket.close(); delivery.execute(() -> { if (epoch.get() == generation) complete.accept(null, new IllegalStateException("之前的任务仍在结束，请稍后重试")); }); }
        }
    }
    public void cancel() { epoch.incrementAndGet(); Ticket old = active.getAndSet(null); if (old != null) { old.close(); } workers.purge(); }
    @Override public void close() { cancel(); workers.shutdownNow(); clock.shutdownNow(); }
}
