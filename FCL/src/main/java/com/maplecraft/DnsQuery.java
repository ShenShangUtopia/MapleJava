package com.maplecraft;

import java.io.*;
import java.net.SocketTimeoutException;
import java.util.concurrent.*;

/** Shared deadline/cancellation boundary for Android asynchronous DNS operations. */
final class DnsQuery {
    interface Start<T> { void begin(CompletableFuture<T> answer) throws IOException; }
    static <T> T run(Start<T> start, Runnable cancel, int timeoutMillis) throws IOException {
        CompletableFuture<T> answer = new CompletableFuture<>();
        try {
            start.begin(answer);
            return answer.get(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (TimeoutException timeout) { throw new SocketTimeoutException("DNS 查询超时"); }
        catch (InterruptedException stopped) { Thread.currentThread().interrupt(); throw new InterruptedIOException("DNS 查询已取消"); }
        catch (ExecutionException | RuntimeException failed) { throw new IOException("系统 DNS 查询失败", failed); }
        finally { cancel.run(); }
    }
}
