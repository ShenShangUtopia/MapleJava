package com.maplecraft;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import org.json.JSONObject;

import java.io.IOException;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.function.Consumer;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** User-started foreground socket bridge, independent of the game activity/task. */
public final class RoomService extends Service {
    public static final String STOP = "com.maplecraft.ROOM_STOP";
    private static final String CHANNEL = "maple-direct-room";
    private static final int NOTIFICATION = 481;
    private static final long ACTIVE_WAKE_LIMIT_MS = 6L * 60 * 60 * 1000;

    public static final class State {
        public final boolean running, ready, host;
        public final String message, code;
        public final int localPort, connections;

        State(boolean running, boolean ready, boolean host, String message, String code, int port, int connections) {
            this.running = running;
            this.ready = ready;
            this.host = host;
            this.message = message;
            this.code = code;
            this.localPort = port;
            this.connections = connections;
        }
    }

    private static final class Request {
        boolean host;
        String address, code;
        int gamePort, listenPort;
    }

    private static volatile State state = idle("尚未开启直连房间");
    private static final CopyOnWriteArraySet<Consumer<State>> observers = new CopyOnWriteArraySet<>();
    private static final Handler stateHandler = new Handler(Looper.getMainLooper());
    private static final AtomicReference<Request> pending = new AtomicReference<>();
    private static final AtomicBoolean active = new AtomicBoolean();
    private static volatile RoomService foregroundRoom;

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final PageTasks.Ticket startup = new PageTasks.Ticket();
    private final AtomicBoolean updateQueued = new AtomicBoolean();
    private final Runnable update = () -> {
        updateQueued.set(false);
        refreshRoom();
    };
    private DirectRoom tunnel;
    private RoomKeys keys;
    private boolean stopped, host;
    private String invitation = "";
    private PowerManager.WakeLock wake;
    private Future<?> work;

    private static State idle(String message) {
        return new State(false, false, false, message, "", 0, 0);
    }

    public static State state() { return state; }

    /** Activities subscribe and unsubscribe on the main thread with their visible lifecycle. */
    static void observe(Consumer<State> listener) {
        if (observers.add(listener)) listener.accept(state);
    }

    static void removeObserver(Consumer<State> listener) {
        observers.remove(listener);
    }

    private static void publishState(State next) {
        state = next;
        if (observers.isEmpty()) return;
        Runnable notify = () -> {
            if (state == next) {
                for (Consumer<State> listener : observers) listener.accept(next);
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) notify.run();
        else stateHandler.post(notify);
    }

    public static boolean host(Context context, String ip, int gamePort, int listenPort) {
        Request request = new Request();
        request.host = true;
        request.address = ip;
        request.gamePort = gamePort;
        request.listenPort = listenPort;
        return start(context, request);
    }

    public static boolean join(Context context, String code) {
        Request request = new Request();
        request.code = code;
        return start(context, request);
    }

    private static synchronized boolean start(Context context, Request request) {
        if (!active.compareAndSet(false, true)) return false;
        pending.set(request);
        publishState(new State(true, false, request.host, "正在准备直连房间…", "", 0, 0));
        try {
            context.startForegroundService(new Intent(context, RoomService.class));
            return true;
        } catch (RuntimeException failure) {
            pending.set(null);
            active.set(false);
            publishState(idle("无法启动联机服务，请保持面板在前台后重试"));
            return false;
        }
    }

    public static void stop(Context context) {
        RoomService room = foregroundRoom;
        if (room == null) {
            if (active.get()) context.startService(new Intent(context, RoomService.class).setAction(STOP));
            return;
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            room.stopRoom();
        } else {
            room.main.post(room::stopRoom);
        }
    }

    public static void recoverAddress(Context context) {
        if (state.running) return;
        restorePreviousAddress(context);
    }

    private static void restorePreviousAddress(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(MapleIntegration.PREFS, MODE_PRIVATE);
        String previousEndpoint = prefs.getString("room_auto_endpoint", "");
        if (previousEndpoint.isEmpty()) return;
        SharedPreferences.Editor edit = prefs.edit();
        if (previousEndpoint.equals(prefs.getString("server", ""))) {
            edit.putString("server", prefs.getString("room_previous_server", "")).putBoolean("pending_server", true);
        }
        edit.remove("room_auto_endpoint").remove("room_previous_server").apply();
    }

    @Override public void onCreate() {
        super.onCreate();
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL, "枫叶直连房间", NotificationManager.IMPORTANCE_LOW));
    }

    private Notification notification(String text) {
        Intent open = new Intent(this, RoomActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        int options = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        PendingIntent view = PendingIntent.getActivity(this, NOTIFICATION, open, options);
        PendingIntent stop = PendingIntent.getService(this, 482,
                new Intent(this, RoomService.class).setAction(STOP), options);
        Notification.Action.Builder stopAction = new Notification.Action.Builder(null, "停止联机", stop);
        if (Build.VERSION.SDK_INT >= 31) stopAction.setAuthenticationRequired(true);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_upload)
                .setContentTitle("枫叶 Java · 直连房间")
                .setContentText(text)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .setContentIntent(view)
                .addAction(stopAction.build())
                .build();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && STOP.equals(intent.getAction())) {
            stopRoom();
            return START_NOT_STICKY;
        }
        if (stopped) return START_NOT_STICKY;
        if (work != null) return START_NOT_STICKY;
        Notification preparing = notification("正在准备连接");
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION, preparing, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        } else {
            startForeground(NOTIFICATION, preparing);
        }
        Request request = pending.getAndSet(null);
        if (request == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        wake = getSystemService(PowerManager.class).newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK, "com.maplecraft:room");
        wake.setReferenceCounted(false);
        wake.acquire(45_000);
        work = worker.submit(() -> prepare(request));
        foregroundRoom = this;
        worker.shutdown();
        return START_NOT_STICKY;
    }

    private static ServerAddress localAddress(int port) {
        return ServerAddress.parse("127.0.0.1:" + port);
    }

    private void prepare(Request request) {
        DirectRoom created = null;
        RoomKeys identity = null;
        String failureHint = request.host
                ? "未能读取本机 Java 世界状态。请在游戏中对局域网开放，并核对游戏显示的端口。"
                : "房间码无法使用。请向房主索取当前房间码，并确认设备时间正确。";
        try {
            startup.check();
            if (request.host) {
                JSONObject game = new JSONObject(MinecraftStatus.query(localAddress(request.gamePort), startup));
                JSONObject version = game.optJSONObject("version");
                if (version == null) throw new IOException("游戏局域网端口未就绪");
                startup.check();
                failureHint = "无法准备房间加密密钥。请关闭面板后重新开房。";
                identity = RoomKeys.create();
                startup.check();
                failureHint = "无法开启房间监听。请核对分享地址，或将监听端口设为 0 后重试。";
                created = DirectRoom.host(identity.tls, RoomCode.literal(request.address),
                        request.listenPort, request.gamePort, version.optString("name", ""), identity.pin);
            } else {
                RoomCode room = RoomCode.decode(request.code);
                failureHint = "无法创建本机连接入口。请重新打开面板并连接。";
                created = DirectRoom.guest(room, 0);
                startup.check();
                failureHint = "未收到房主的 Java 世界状态。请确认世界仍已开放，并检查双方网络是否可达。";
                JSONObject game = queryGuestStatusWithRetry(created.localPort());
                if (game.optJSONObject("version") == null) throw new IOException("未收到 Java 世界状态");
            }
            startup.check();
            DirectRoom prepared = created;
            RoomKeys roomIdentity = identity;
            if (!main.post(() -> publish(request.host, prepared, roomIdentity))) closeRoom(prepared, roomIdentity);
        } catch (Exception failure) {
            closeRoom(created, identity);
            String message = MultiplayerHelper.describeDirectRoomError(failure, request.host, failureHint);
            main.post(() -> finishRoom(message));
        } finally {
            startup.close();
        }
    }

    private JSONObject queryGuestStatusWithRetry(int localPort) throws IOException, org.json.JSONException, InterruptedException {
        IOException last = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            startup.check();
            try {
                return new JSONObject(MinecraftStatus.query(localAddress(localPort), startup, 15_000));
            } catch (IOException e) {
                last = e;
                if (attempt == 0) {
                    try {
                        Thread.sleep(1200L);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw e;
                    }
                }
            }
        }
        throw last != null ? last : new IOException("未收到 Java 世界状态");
    }

    private void publish(boolean hosting, DirectRoom prepared, RoomKeys identity) {
        if (stopped) {
            closeRoom(prepared, identity);
            return;
        }
        tunnel = prepared;
        keys = identity;
        host = hosting;
        try {
            invitation = host ? tunnel.ticket().encode() : "";
            tunnel.observe(this::queueRefresh);
            refreshRoom();
        } catch (Exception failure) {
            finishRoom("房间已准备，但无法发布联机状态。请重新开房或加入。");
        }
    }

    private void queueRefresh() {
        if (updateQueued.compareAndSet(false, true)) main.post(update);
    }

    private void refreshRoom() {
        if (stopped || tunnel == null) return;
        if (tunnel.isClosed()) {
            finishRoom("房间已到期或监听已停止，请重新开房或加入");
            return;
        }
        int connections = tunnel.connections();
        if (connections > 0) {
            if (!wake.isHeld()) wake.acquire(ACTIVE_WAKE_LIMIT_MS);
        } else if (wake.isHeld()) {
            wake.release();
        }
        boolean ready = tunnel.isReachable();
        State previous = state;
        if (previous.localPort != 0 && previous.ready == ready && previous.connections == connections) return;
        String message = ready
                ? host ? "房间已开启，等待持有码的设备直连" : "本地入口已就绪，请在游戏的「直接连接」中粘贴地址"
                : host ? "游戏端口暂不可用。保持世界开放，或用新端口重新开房"
                : "暂时连不上房主。房间正在重试，恢复后本地地址继续有效";
        publishState(new State(true, ready, host, message, ready ? invitation : "", tunnel.localPort(), connections));
        if (previous.localPort == 0 || previous.ready != ready) {
            String text = ready ? host ? "房间可加入" : "本地入口已就绪" : "连接异常，正在重试";
            getSystemService(NotificationManager.class).notify(NOTIFICATION, notification(text));
        }
    }

    private String finalMessage = "直连房间已停止";

    private void stopRoom() {
        if (stopped) return;
        startup.close();
        finishRoom("直连房间已停止");
    }

    private void finishRoom(String message) {
        if (stopped) return;
        stopped = true;
        finalMessage = message;
        stopSelf();
    }

    private static void closeRoom(DirectRoom room, RoomKeys identity) {
        if (room != null) room.close();
        if (identity != null) {
            Thread cleanup = new Thread(identity::close, "maple-room-key-close");
            cleanup.setDaemon(true);
            cleanup.start();
        }
    }

    @Override public void onDestroy() {
        if (foregroundRoom == this) foregroundRoom = null;
        stopped = true;
        startup.close();
        // Let any queued handoff finish so its local socket and key can be disposed.
        main.removeCallbacks(update);
        if (work != null) work.cancel(true);
        worker.shutdownNow();
        closeRoom(tunnel, keys);
        if (wake != null && wake.isHeld()) wake.release();
        pending.set(null);
        restorePreviousAddress(this);
        stopForeground(true);
        super.onDestroy();
        synchronized (RoomService.class) {
            active.set(false);
            if (state.running) publishState(idle(finalMessage));
        }
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
