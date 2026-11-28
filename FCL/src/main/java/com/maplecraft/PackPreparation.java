package com.maplecraft;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;
import java.util.zip.ZipFile;
import java.util.zip.CRC32;

/** Copies an import to app storage and checks its basic archive format before handoff. */
public final class PackPreparation {
    public static final long RESERVE = 64L * 1024 * 1024;
    private static final byte[] SEVEN_Z_SIGNATURE = {0x37, 0x7a, (byte) 0xbc, (byte) 0xaf, 0x27, 0x1c};
    public static final class Problem extends IOException {
        public Problem(String message) { super(message); }
        public Problem(String message, Throwable cause) { super(message, cause); }
    }
    public static final class Cancelled extends InterruptedIOException {
        Cancelled() { super("整合包准备已取消"); }
    }
    private PackPreparation() { }
    public static String extension(String displayName) throws Problem {
        String name = displayName == null ? "" : displayName.toLowerCase(Locale.ROOT);
        int dot = name.lastIndexOf('.');
        String extension = dot < 0 ? "" : name.substring(dot);
        switch (extension) {
            case ".zip":
            case ".mrpack":
            case ".7z":
                return extension;
            default:
                throw new Problem("请选择 .zip、.mrpack 或 .7z 整合包");
        }
    }
    public static File prepare(InputStream source, File cache, String displayName, long expected, long available,
                               BooleanSupplier cancelled, LongConsumer progress) throws IOException {
        String extension = extension(displayName);
        long budget = Math.max(0, available - RESERVE);
        if (budget == 0 || expected > budget) throw new Problem("可用空间不足，复制整合包后还需保留至少64MB空间");
        if (!cache.isDirectory() && !cache.mkdirs()) throw new Problem("无法创建整合包准备目录");
        File partial = File.createTempFile("maple-import-", ".part", cache);
        File ready = new File(cache, partial.getName().replace(".part", extension));
        boolean complete = false;
        try {
            long copied = 0;
            try (OutputStream out = new BufferedOutputStream(new FileOutputStream(partial))) {
                byte[] buffer = new byte[65536]; int n;
                while (true) {
                    check(cancelled);
                    n = source.read(buffer); if (n < 0) break;
                    if (n == 0) continue;
                    if (n > budget - copied) throw new Problem("复制过程中可用空间不足，请释放空间后重试");
                    if (expected > 0 && n > expected - copied)
                        throw new Problem("文件大小与提供方信息不一致，请重新选择文件或重新下载后重试");
                    out.write(buffer, 0, n); copied += n; progress.accept(copied);
                }
            }
            check(cancelled);
            if (expected > 0 && copied != expected)
                throw new Problem("文件未完整复制，或提供方文件大小已变化；请重新选择文件或重新下载后重试");
            if (".7z".equals(extension)) {
                checkSevenZHeader(partial);
            } else {
                try (ZipFile archive = new ZipFile(partial)) {
                    if (archive.size() == 0) throw new Problem("压缩包为空，不包含可安装内容");
                    if (".mrpack".equals(extension) && archive.getEntry("modrinth.index.json") == null)
                        throw new Problem("不是有效的Modrinth整合包：缺少modrinth.index.json");
                } catch (java.util.zip.ZipException invalid) {
                    throw new Problem("文件不是可读取的ZIP整合包，可能未下载完整", invalid);
                }
            }
            check(cancelled);
            if (!partial.renameTo(ready)) throw new Problem("无法完成整合包准备，请检查存储空间");
            complete = true; return ready;
        } finally {
            if (!complete) { partial.delete(); ready.delete(); }
        }
    }
    private static void checkSevenZHeader(File file) throws IOException {
        byte[] header = new byte[32];
        try (DataInputStream input = new DataInputStream(new FileInputStream(file))) {
            input.readFully(header);
        } catch (EOFException truncated) {
            throw new Problem("7z 整合包不完整，请重新下载", truncated);
        }
        ByteBuffer bytes = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
        CRC32 crc = new CRC32();
        crc.update(header, 12, 20);
        long offset = bytes.getLong(12);
        long size = bytes.getLong(20);
        long remaining = file.length() - header.length;
        if (!Arrays.equals(SEVEN_Z_SIGNATURE, Arrays.copyOf(header, SEVEN_Z_SIGNATURE.length))
                || header[6] != 0 || crc.getValue() != Integer.toUnsignedLong(bytes.getInt(8))
                || offset < 0 || offset > remaining || size <= 0 || size > remaining - offset) {
            throw new Problem("文件不是完整的 7z 整合包");
        }
    }
    private static void check(BooleanSupplier cancelled) throws Cancelled {
        if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted()) throw new Cancelled();
    }
}
