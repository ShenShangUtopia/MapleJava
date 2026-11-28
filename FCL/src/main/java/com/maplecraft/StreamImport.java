package com.maplecraft;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;

/** 把选择器给的流复制成本地文件：可取消、按字节回报；失败或取消时不留下半截文件。 */
public final class StreamImport {
    private StreamImport() {}

    /** 进度回报间隔（字节）。 */
    static final int REPORT_EVERY = 1 << 20;

    public static final class SizeMismatchException extends IOException {
        SizeMismatchException(long copied, long expected) {
            super("读取的文件大小不符（" + copied + " / " + expected + " 字节），请重新选择或先复制到手机存储");
        }
    }

    /**
     * @param expected 已知大小（未知传 -1）；已知时复制结果必须一致，防止静默截断
     * @param progress 收到累计已复制字节数
     */
    public static Path copy(InputStream in, Path dest, long expected, BooleanSupplier cancelled, LongConsumer progress) throws IOException {
        if (in == null) throw new IOException("无法读取所选文件，请重新选择");
        Path parent = dest.toAbsolutePath().getParent();
        Path part = null;
        try {
            try (InputStream source = in) {
                Files.createDirectories(parent);
                part = Files.createTempFile(parent, ".maple-pick-", ".part");
                try (OutputStream out = Files.newOutputStream(part)) {
                    byte[] buffer = new byte[64 * 1024];
                    long done = 0, reported = 0;
                    int count;
                    while ((count = source.read(buffer)) != -1) {
                        checkCancelled(cancelled);
                        done += count;
                        if (expected >= 0 && done > expected) throw new SizeMismatchException(done, expected);
                        out.write(buffer, 0, count);
                        if (progress != null && done - reported >= REPORT_EVERY) {
                            reported = done;
                            progress.accept(done);
                        }
                    }
                    if (expected >= 0 && done != expected) throw new SizeMismatchException(done, expected);
                    if (progress != null) progress.accept(done);
                }
            }
            checkCancelled(cancelled);
            Files.move(part, dest, StandardCopyOption.REPLACE_EXISTING);
            return dest;
        } finally {
            if (part != null) part.toFile().delete();
        }
    }

    private static void checkCancelled(BooleanSupplier cancelled) throws InterruptedIOException {
        if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted())
            throw new InterruptedIOException("已取消");
    }
}
