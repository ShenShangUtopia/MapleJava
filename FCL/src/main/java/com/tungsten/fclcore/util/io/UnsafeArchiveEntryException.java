package com.tungsten.fclcore.util.io;

import java.io.IOException;

/** An archive path rejected before any content is written outside the destination. */
public final class UnsafeArchiveEntryException extends IOException {
    public UnsafeArchiveEntryException(String name) {
        super("压缩包内含非法路径，已拒绝导入（条目：" + name + "）");
    }
}
