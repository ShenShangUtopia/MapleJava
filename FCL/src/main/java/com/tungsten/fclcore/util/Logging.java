/*
 * Hello Minecraft! Launcher
 * Copyright (C) 2020  huangyuhui <huanghongxun2008@126.com> and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package com.tungsten.fclcore.util;

import com.tungsten.fclcore.util.io.IOUtils;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.logging.*;

public final class Logging {
    private Logging() {
    }

    public static final Logger LOG = Logger.getLogger("FCL");
    private static final ByteArrayOutputStream storedLogs = new RecentLogBuffer();

    /** Keep the newest launcher logs for diagnostics. Disk logging is independent. */
    private static final class RecentLogBuffer extends ByteArrayOutputStream {
        private static final int LIMIT = 2 * 1024 * 1024;

        RecentLogBuffer() {
            super(IOUtils.DEFAULT_BUFFER_SIZE);
        }

        @Override public synchronized void write(byte[] bytes, int offset, int length) {
            if (length > LIMIT) {
                int end = offset + length;
                offset = end - LIMIT;
                while (offset < end && (bytes[offset] & 0xc0) == 0x80) offset++;
                length = end - offset;
            }
            makeRoom(length);
            super.write(bytes, offset, length);
        }

        @Override public synchronized void write(int value) {
            makeRoom(1);
            super.write(value);
        }

        private void makeRoom(int length) {
            if (length <= LIMIT - count) return;
            int drop = Math.max(count / 2, count - (LIMIT - length));
            while (drop < count && (buf[drop] & 0xc0) == 0x80) drop++;
            System.arraycopy(buf, drop, buf, 0, count - drop);
            count -= drop;
        }
    }
    private static FileHandler activeFileHandler;
    private static Path activeLogFolder;
    private static boolean consoleInstalled;
    private static boolean memoryInstalled;

    private static volatile String[] accessTokens = new String[0];

    public static synchronized void registerAccessToken(String token) {
        final String[] oldAccessTokens = accessTokens;
        final String[] newAccessTokens = Arrays.copyOf(oldAccessTokens, oldAccessTokens.length + 1);

        newAccessTokens[oldAccessTokens.length] = token;

        accessTokens = newAccessTokens;
    }

    public static String filterForbiddenToken(String message) {
        if (message == null) return "";
        for (String token : accessTokens)
            message = message.replace(token, "<access token>");
        return message;
    }

    public static synchronized void start(Path logFolder) {
        LOG.setLevel(Level.ALL);
        LOG.setUseParentHandlers(false);
        installConsole();
        if (!memoryInstalled) {
            installMemoryHandler();
            memoryInstalled = true;
        }

        Path folder = logFolder.toAbsolutePath().normalize();
        if (folder.equals(activeLogFolder)) return;

        FileHandler next = null;
        try {
            if (Files.isRegularFile(folder))
                Files.delete(folder);

            Files.createDirectories(folder);
            next = new FileHandler(folder.resolve("fcl.log").toString());
            next.setLevel(Level.FINEST);
            next.setFormatter(new DefaultFormatter());
            next.setEncoding("UTF-8");
        } catch (IOException e) {
            if (next != null) next.close();
            System.err.println("Unable to create fcl.log\n" + StringUtils.getStackTrace(e));
            return;
        }
        if (activeFileHandler != null) {
            LOG.removeHandler(activeFileHandler);
            activeFileHandler.close();
        }
        LOG.addHandler(next);
        activeFileHandler = next;
        activeLogFolder = folder;
    }

    private static void installMemoryHandler() {
        LOG.setFilter(record -> {
            record.setMessage(format(record));
            return true;
        });

        StreamHandler streamHandler = new StreamHandler(storedLogs, new DefaultFormatter()) {
            @Override
            public synchronized void publish(LogRecord record) {
                super.publish(record);
                flush();
            }
        };
        try {
            streamHandler.setEncoding("UTF-8");
        } catch (UnsupportedEncodingException e) {
            e.printStackTrace();
        }
        streamHandler.setLevel(Level.ALL);
        LOG.addHandler(streamHandler);
    }

    public static synchronized void initForTest() {
        LOG.setLevel(Level.ALL);
        LOG.setUseParentHandlers(false);
        installConsole();
    }

    private static void installConsole() {
        if (consoleInstalled) return;
        ConsoleHandler consoleHandler = new ConsoleHandler();
        consoleHandler.setFormatter(new DefaultFormatter());
        consoleHandler.setLevel(Level.FINER);
        LOG.addHandler(consoleHandler);
        consoleInstalled = true;
    }

    public static byte[] getRawLogs() {
        return storedLogs.toByteArray();
    }

    public static String getLogs() {
        try {
            return storedLogs.toString("UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new InternalError(e);
        }
    }

    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault());

    private static String format(LogRecord record) {
        String message = filterForbiddenToken(record.getMessage());

        StringBuilder builder = new StringBuilder(128 + message.length());
        builder.append('[');
        TIME_FORMATTER.formatTo(Instant.ofEpochMilli(record.getMillis()), builder);
        builder.append(']');

        builder.append(" [")
                .append(record.getSourceClassName())
                .append('.')
                .append(record.getSourceMethodName())
                .append('/')
                .append(record.getLevel().getName())
                .append("] ")
                .append(message)
                .append('\n');


        Throwable thrown = record.getThrown();
        if (thrown == null) {
            return builder.toString();
        } else {
            StringWriter writer = new StringWriter(builder.length() + 2048);
            writer.getBuffer().append(builder);
            try (PrintWriter printWriter = new PrintWriter(writer)) {
                thrown.printStackTrace(printWriter);
            }

            return writer.toString();
        }
    }

    private static final class DefaultFormatter extends Formatter {
        @Override
        public String format(LogRecord record) {
            return record.getMessage();
        }
    }
}
