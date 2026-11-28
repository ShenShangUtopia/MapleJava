package com.maplecraft;

import java.io.File;
import java.io.InterruptedIOException;
import java.util.Objects;

/** Owns an app-created import file until the next activity has accepted it. */
public final class ImportSession implements AutoCloseable {
    private File staged;
    private boolean closed;

    public synchronized File stage(File file) throws InterruptedIOException {
        Objects.requireNonNull(file);
        if (closed) {
            file.delete();
            throw new InterruptedIOException("整合包准备已取消");
        }
        if (staged != null && !staged.equals(file)) staged.delete();
        staged = file;
        return file;
    }

    public synchronized boolean handOff() {
        if (closed || staged == null) return false;
        staged = null;
        return true;
    }

    @Override public synchronized void close() {
        closed = true;
        if (staged != null) {
            staged.delete();
            staged = null;
        }
    }
}
