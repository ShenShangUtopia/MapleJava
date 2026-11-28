package com.maplecraft;

import javax.swing.*;
import javax.swing.text.AbstractDocument;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.DocumentFilter;
import java.awt.BorderLayout;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.net.BindException;
import java.net.Socket;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Computer joining companion for the same room codes used by Android. */
public final class MapleRoomDesktop {
    private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "maple-desktop-connect");
        thread.setDaemon(true);
        return thread;
    });
    private Socket connectingSocket;
    private DirectRoom room;
    private boolean connecting;
    private volatile long generation;

    private final JFrame frame = new JFrame("枫叶 Java · 房间码直连加入端");
    private final JTextField code = new JTextField();
    private final JTextArea status = new JTextArea("粘贴手机生成的 MJ1- 房间码。", 8, 42);
    private final JButton join = new JButton("连接房间");
    private final JButton copy = new JButton("复制游戏连接地址");

    private MapleRoomDesktop() {
        JPanel panel = new JPanel(new BorderLayout(10, 10));
        panel.setBorder(BorderFactory.createEmptyBorder(18, 18, 18, 18));
        panel.add(new JLabel("房间码"), BorderLayout.NORTH);
        JPanel middle = new JPanel(new BorderLayout(8, 8));
        middle.add(code, BorderLayout.NORTH);
        status.setEditable(false);
        status.setLineWrap(true);
        status.setWrapStyleWord(true);
        middle.add(new JScrollPane(status), BorderLayout.CENTER);
        panel.add(middle, BorderLayout.CENTER);
        JPanel buttons = new JPanel();
        buttons.add(join);
        buttons.add(copy);
        JButton stop = new JButton("停止连接");
        buttons.add(stop);
        panel.add(buttons, BorderLayout.SOUTH);
        frame.setContentPane(panel);
        frame.pack();
        frame.setLocationByPlatform(true);
        frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);

        ((AbstractDocument) code.getDocument()).setDocumentFilter(new DocumentFilter() {
            @Override public void insertString(FilterBypass bypass, int offset, String text, AttributeSet attrs)
                    throws BadLocationException {
                replace(bypass, offset, 0, text, attrs);
            }

            @Override public void replace(FilterBypass bypass, int offset, int length, String text, AttributeSet attrs)
                    throws BadLocationException {
                if (bypass.getDocument().getLength() - length + (text == null ? 0 : text.length()) <= 512)
                    super.replace(bypass, offset, length, text, attrs);
            }
        });

        copy.setEnabled(false);
        join.addActionListener(event -> join());
        code.addActionListener(event -> join());
        stop.addActionListener(event -> stop());
        copy.addActionListener(event -> {
            if (room != null && room.isReachable()) {
                Toolkit.getDefaultToolkit().getSystemClipboard().setContents(
                        new StringSelection(endpoint(room)), null);
            }
        });
        frame.addWindowListener(new WindowAdapter() {
            @Override public void windowClosed(WindowEvent event) {
                stop();
                worker.shutdownNow();
            }
        });
        frame.setVisible(true);
    }

    private static String endpoint(DirectRoom room) { return "127.0.0.1:" + room.localPort(); }

    private void stop() {
        Socket pending;
        synchronized (this) {
            generation++;
            pending = connectingSocket;
            connectingSocket = null;
        }
        if (pending != null) try { pending.close(); } catch (Exception ignored) {}
        DirectRoom previous = room;
        room = null;
        if (previous != null) previous.close();
        connecting = false;
        join.setEnabled(true);
        copy.setEnabled(false);
        status.setText("已停止连接。");
    }

    private void join() {
        if (connecting || room != null) return;
        final RoomCode invitation;
        try {
            invitation = RoomCode.decode(code.getText());
        } catch (Exception failure) {
            status.setText(failure.getMessage());
            return;
        }
        connecting = true;
        join.setEnabled(false);
        status.setText("正在验证房主连接与证书…");
        long request = ++generation;
        worker.execute(() -> connect(invitation, request));
    }

    private void connect(RoomCode invitation, long request) {
        DirectRoom created = null;
        try {
            if (request != generation) return;
            DirectRoom.verify(invitation, socket -> {
                synchronized (this) {
                    if (request != generation) {
                        try { socket.close(); } catch (Exception ignored) {}
                    } else {
                        connectingSocket = socket;
                    }
                }
            });
            if (request != generation) return;
            try {
                created = DirectRoom.guest(invitation, 25566);
            } catch (BindException busy) {
                created = DirectRoom.guest(invitation, 0);
            }
            DirectRoom ready = created;
            SwingUtilities.invokeLater(() -> {
                if (request != generation) {
                    ready.close();
                    return;
                }
                room = ready;
                connecting = false;
                ready.observe(() -> SwingUtilities.invokeLater(() -> refresh(ready)));
            });
        } catch (Exception failure) {
            if (created != null) created.close();
            SwingUtilities.invokeLater(() -> {
                if (request != generation) return;
                connecting = false;
                join.setEnabled(true);
                status.setText("直连未成功。请确认手机世界仍在开放、房间码有效，并且房主允许入站连接。");
            });
        } finally {
            synchronized (this) {
                if (request == generation) connectingSocket = null;
            }
        }
    }

    private void refresh(DirectRoom current) {
        if (room != current) return;
        if (current.isClosed()) {
            room = null;
            copy.setEnabled(false);
            join.setEnabled(true);
            status.setText("房间已到期或已停止，请重新获取房间码。");
            return;
        }
        boolean reachable = current.isReachable();
        if (copy.isEnabled() == reachable && !status.getText().startsWith("正在验证")) return;
        copy.setEnabled(reachable);
        status.setText(reachable
                ? "在 Java 版多人游戏中选择「直接连接」，输入 " + endpoint(current)
                : "暂时连不上房主，正在重试。恢复后仍可使用 " + endpoint(current));
    }

    public static void main(String[] args) { SwingUtilities.invokeLater(MapleRoomDesktop::new); }
}
