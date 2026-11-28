package com.maplecraft;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.*;
import android.view.*;
import android.widget.*;
import com.tungsten.fcl.R;
import com.tungsten.fcl.setting.Accounts;
import com.tungsten.fclcore.auth.Account;
import com.tungsten.fclcore.auth.offline.OfflineAccount;
import java.net.*;
import java.util.*;

/** Separate task: opening the room panel must never clear/destroy the running game task. */
public final class RoomActivity extends FoldAwareActivity {
    private LinearLayout body;
    private TextView status, invitation, accountStatus;
    private EditText hostIp, gamePort, roomPort, joinCode;
    private Button copy, stopButton, retry, openRoom, pasteRoom, joinRoom, switchOffline, scanPort;
    private ProgressBar preparing;
    private RoomService.State renderedState;
    private enum Attempt { HOST, JOIN }
    private Attempt lastAttempt;
    private final java.util.function.Consumer<RoomService.State> stateListener = this::render;
    private ScrollView scroll;
    private final PageTasks tasks=new PageTasks(r->runOnUiThread(r));
    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
    private TextView label(String text, int size) {
        TextView item = new TextView(this);
        item.setText(text);
        item.setTextSize(size);
        item.setTextColor(size >= 20 ? MapleVisuals.TEXT : MapleVisuals.MUTED);
        item.setPadding(0, dp(size >= 20 ? 16 : 6), 0, dp(8));
        if (size >= 20) {
            item.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            androidx.core.view.ViewCompat.setAccessibilityHeading(item, true);
        }
        body.addView(item, new LinearLayout.LayoutParams(-1, -2));
        return item;
    }
    private EditText input(String title, String hint, String text, int type) {
        TextView caption = label(title, 14);
        EditText field = new EditText(this);
        field.setId(View.generateViewId());
        caption.setLabelFor(field.getId());
        field.setHint(hint);
        field.setText(text);
        field.setTextColor(MapleVisuals.TEXT);
        field.setHintTextColor(MapleVisuals.MUTED);
        field.setInputType(type);
        field.setSingleLine();
        field.setPadding(dp(14), dp(9), dp(14), dp(9));
        field.setMinHeight(dp(48));
        MapleVisuals.styleInput(field);
        field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(512)});
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1, -2);
        layout.topMargin = dp(8);
        body.addView(field, layout);
        return field;
    }
    private Button button(String text, Runnable action) { return button(text, action, false); }
    private Button button(String text, Runnable action, boolean primary) {
        Button item = new Button(this);
        item.setText(text);
        MapleVisuals.styleButton(item, primary);
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1, -2);
        layout.topMargin = dp(8);
        body.addView(item, layout);
        item.setOnClickListener(v -> action.run());
        return item;
    }
    private void statusCard(TextView view) {
        view.setTextColor(MapleVisuals.STATUS_TEXT);
        view.setPadding(dp(14), dp(12), dp(14), dp(12));
        view.setBackground(MapleVisuals.surface(this, MapleVisuals.STATUS_SURFACE, 12, 0));
        LinearLayout.LayoutParams layout = (LinearLayout.LayoutParams) view.getLayoutParams();
        layout.topMargin = dp(8);
        view.setLayoutParams(layout);
    }
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        getWindow().setStatusBarColor(MapleVisuals.BACKGROUND);
        getWindow().setNavigationBarColor(MapleVisuals.BACKGROUND);
        RoomService.recoverAddress(this);
        scroll = new ScrollView(this);
        scroll.setBackground(MapleVisuals.backdrop(this));
        scroll.setFillViewport(true);
        body = new LinearLayout(this) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int width = Math.min(View.MeasureSpec.getSize(widthSpec), dp(680));
                super.onMeasure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), heightSpec);
            }
        };
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(20), dp(8), dp(20), dp(24));
        scroll.addView(body, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_HORIZONTAL));
        setContentView(scroll);
        label("房间码直连",30);
        label("同一 Wi‑Fi 下，可直接在游戏里输入房主的局域网 IP 和游戏端口。跨网络使用房间码时，需要双方可达的地址。",14);
        status=label("尚未开启直连房间",15);
        statusCard(status);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        preparing = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        preparing.setIndeterminate(true);
        preparing.setVisibility(View.GONE);
        preparing.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        body.addView(preparing, new LinearLayout.LayoutParams(-1, dp(8)));
        retry = button("重新连接", () -> {
            if (lastAttempt == Attempt.HOST) host();
            else if (lastAttempt == Attempt.JOIN) join(joinCode.getText().toString());
        });
        retry.setVisibility(View.GONE);
        invitation = label("", 15);
        statusCard(invitation);
        invitation.setVisibility(View.GONE);
        copy = button("复制房间码", this::copyReadyEndpoint);
        copy.setVisibility(View.GONE);
        pasteRoom = button("粘贴房间码并连接", this::joinFromClipboard, true);
        label("手机开房",20);
        label("1. 确认用离线账号进游戏（正版和离线朋友都能进）\n2. 在世界里按暂停点「对局域网开放」\n3. 回到这里点「自动检测本机游戏端口」并开房",14);
        accountStatus = label("", 14);
        statusCard(accountStatus);
        switchOffline = button("一键切换为同名离线身份", this::switchToOffline);
        switchOffline.setVisibility(View.GONE);
        refreshAccountBanner();
        hostIp=input("房主地址", "分享给对方的数字IP",saved==null?"":saved.getString("hostIp",""),android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        button("选择本机地址候选",this::addresses);
        gamePort=input("世界开放后显示的端口", "游戏局域网端口",saved==null?"":saved.getString("gamePort",""),android.text.InputType.TYPE_CLASS_NUMBER);
        scanPort = button("自动检测本机游戏端口", this::scanLocalLanPort);
        roomPort=input("监听端口（可选）", "房间监听端口：0表示随机",saved==null?"":saved.getString("roomPort",""),android.text.InputType.TYPE_CLASS_NUMBER);
        label("局域网选择Wi-Fi/热点的私有地址。远程选择公网IPv6候选，或手填自己的公网IPv4。IPv4端口映射需由网络所有者配置，映射到上面的房间端口；这里不会自动修改路由器。公网候选地址并不代表入站已放行。",13);
        openRoom = button("开启手机房间", this::host);
        label("通过房间码加入",20);joinCode=input("好友的房间码", "粘贴以 MJ1- 开头的房间码","",android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);joinCode.setSaveEnabled(false);
        joinCode.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        joinCode.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(1024)});
        joinRoom = button("通过房间码连接", () -> join(joinCode.getText().toString()));
        button("切回游戏 / 启动器",this::game,true);
        stopButton = button("停止当前联机", () -> {
            if (RoomService.state().running) {
                lastAttempt = null;
                RoomService.stop(this);
            }
        });
        stopButton.setEnabled(RoomService.state().running);
        label("房间码包含地址与临时连接密钥，持有码的人可尝试加入；6小时后失效。TLS通道验证证书指纹，但游戏版本、模组与账号认证仍须兼容。它不绕过正版认证，也不能代替Minecraft世界本身。电脑需要配套加入端；手机加入后请复制本地地址，在游戏的多人游戏→直接连接中粘贴；不会自动切换正在运行的游戏。",13);
        label("空闲房间允许手机休眠。等待朋友加入时请保持游戏和网络可用。连接恢复后可用原地址重新进入；换了游戏端口需重新开房。",13);
        restoreFormAfterResize();
    }

    /** The invitation contains a temporary credential, so keep it in memory across configuration changes. */
    private static final class FormDraft {
        String invitation;
        Attempt lastAttempt;
        int focusedChild, selectionStart, selectionEnd, firstVisibleChild;
        float scrollFraction;
    }

    @Override public Object onRetainNonConfigurationInstance() {
        FormDraft draft = new FormDraft();
        draft.invitation = joinCode.getText().toString();
        draft.lastAttempt = lastAttempt;
        View focus = getCurrentFocus();
        draft.focusedChild = body.indexOfChild(focus);
        if (focus instanceof EditText editor) {
            draft.selectionStart = editor.getSelectionStart();
            draft.selectionEnd = editor.getSelectionEnd();
        }
        for (int i = 0; i < body.getChildCount(); i++) {
            View child = body.getChildAt(i);
            if (child.getBottom() > scroll.getScrollY()) {
                draft.firstVisibleChild = i;
                draft.scrollFraction = (float) (scroll.getScrollY() - child.getTop()) / Math.max(1, child.getHeight());
                break;
            }
        }
        return draft;
    }

    private void restoreFormAfterResize() {
        if (!(getLastNonConfigurationInstance() instanceof FormDraft draft)) return;
        joinCode.setText(draft.invitation);
        lastAttempt = draft.lastAttempt;
        if (body.getChildAt(draft.focusedChild) instanceof EditText field && field.requestFocus()) {
            int length = field.length();
            field.setSelection(Math.max(0, Math.min(length, draft.selectionStart)),
                    Math.max(0, Math.min(length, draft.selectionEnd)));
        }
        scroll.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                scroll.getViewTreeObserver().removeOnPreDrawListener(this);
                View anchor = body.getChildAt(draft.firstVisibleChild);
                if (anchor != null) scroll.scrollTo(0, anchor.getTop() + Math.round(draft.scrollFraction * anchor.getHeight()));
                return true;
            }
        });
    }

    private void copyReadyEndpoint() {
        RoomService.State current = RoomService.state();
        ClipboardManager clipboard = getSystemService(ClipboardManager.class);
        if (!current.ready || clipboard == null) return;
        String value = current.host ? current.code : "127.0.0.1:" + current.localPort;
        if (value.isEmpty()) return;
        ClipData clip = ClipData.newPlainText(current.host ? "枫叶直连房间码" : "游戏连接地址", value);
        if (current.host) {
            PersistableBundle extras = new PersistableBundle();
            extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
            clip.getDescription().setExtras(extras);
        }
        clipboard.setPrimaryClip(clip);
        Toast.makeText(this, current.host ? "房间码已复制，请发给准备加入的人"
                : "本地地址已复制，请粘贴到游戏的「直接连接」", Toast.LENGTH_LONG).show();
    }

    private void host() {
        if (RoomService.state().running) return;
        InetAddress ip;
        try {
            ip = RoomCode.literal(hostIp.getText().toString());
            if (ip.isLoopbackAddress() || ip.isLinkLocalAddress() || ip.isAnyLocalAddress() || ip.isMulticastAddress())
                throw new java.io.IOException("请选择其他设备可达的地址");
        } catch (java.io.IOException invalid) {
            fieldError(hostIp, invalid.getMessage());
            return;
        }
        int game, listen;
        try {
            game = parsePort(gamePort.getText().toString(), false);
        } catch (IllegalArgumentException invalid) {
            fieldError(gamePort, invalid.getMessage());
            return;
        }
        try {
            listen = parsePort(roomPort.getText().toString(), true);
        } catch (IllegalArgumentException invalid) {
            fieldError(roomPort, invalid.getMessage());
            return;
        }
        Account current = launcherConfigReady() ? Accounts.getSelectedAccount() : null;
        if (MultiplayerHelper.isOnlineAccount(current)) {
            String currentName = MultiplayerHelper.accountDisplayName(current);
            String offlineName = MultiplayerHelper.offlineNameFor(current.getUsername());
            MapleVisuals.dialog(this)
                    .setTitle(R.string.maple_mp_online_host_title)
                    .setMessage(getString(R.string.maple_mp_online_host_msg, currentName))
                    .setPositiveButton(getString(R.string.maple_mp_switch_offline, offlineName), (d, w) -> switchToOffline())
                    .setNeutralButton(R.string.maple_mp_continue_anyway, (d, w) -> startHostNow(ip, game, listen))
                    .setNegativeButton(R.string.dialog_negative, null)
                    .show();
            return;
        }
        startHostNow(ip, game, listen);
    }

    private void startHostNow(InetAddress ip, int game, int listen) {
        lastAttempt = Attempt.HOST;
        notifications();
        RoomService.host(this, ip.getHostAddress(), game, listen);
        showConnectionStatus();
    }

    private static final java.util.concurrent.atomic.AtomicBoolean BOOTING = new java.util.concurrent.atomic.AtomicBoolean();
    private String bootProblem;
    private String bootFailure;

    /**
     * 从首页直接打开时启动器配置还没加载；账号列表要在初始化之后才有内容。
     * 初始化含 IO 和版本目录扫描，放后台跑（LauncherBoot），完成后刷新横幅；这里只返回「现在是否就绪」。
     */
    private boolean launcherConfigReady() {
        if (com.tungsten.fcl.setting.ConfigHolder.isInit()) return true;
        if (!com.tungsten.fcl.util.LegalAgreement.isAccepted(this)) {
            bootProblem = "还没同意用户协议：请先回首页点「开始游戏」或进游戏库完成首次准备";
            return false;
        }
        if (!com.tungsten.fclauncher.utils.FCLPath.hasSharedStoragePermission(this)
                && !com.tungsten.fclauncher.utils.FCLPath.usesPrivateStorage(this)) {
            bootProblem = "还没选择游戏文件位置：请先回首页进一次游戏库完成存储设置";
            return false;
        }
        // 本页已失败过一次就不自动重试（否则刷新横幅会无限重来），重新打开本页再试
        if (bootFailure != null) {
            bootProblem = bootFailure;
            return false;
        }
        bootProblem = null;
        if (BOOTING.compareAndSet(false, true)) {
            Context app = getApplicationContext();
            new Thread(() -> {
                String problem = null;
                try {
                    LauncherBoot.ensureInitialized(app);
                } catch (Throwable failure) {
                    android.util.Log.w("RoomActivity", "Launcher config not ready", failure);
                    problem = "账号读取失败，请回首页进一次游戏库后再试";
                } finally {
                    BOOTING.set(false);
                }
                String shown = problem;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    bootFailure = shown;
                    refreshAccountBanner();
                });
            }, "maple-room-boot").start();
        }
        return false;
    }

    private void refreshAccountBanner() {
        if (accountStatus == null || switchOffline == null) return;
        if (!launcherConfigReady()) {
            accountStatus.setText(bootProblem != null ? bootProblem : "正在读取账号…");
            accountStatus.setTextColor(0xfff4b860);
            switchOffline.setVisibility(View.GONE);
            return;
        }
        Account current = Accounts.getSelectedAccount();
        if (current == null) {
            accountStatus.setText("当前未选择账号：离线和正版朋友都可以玩，建议先选一个离线账号再开房");
            accountStatus.setTextColor(0xfff4b860);
            switchOffline.setVisibility(View.VISIBLE);
            switchOffline.setText("一键创建离线账号「Player」");
        } else if (MultiplayerHelper.isOnlineAccount(current)) {
            String name = MultiplayerHelper.accountDisplayName(current);
            String offlineName = MultiplayerHelper.offlineNameFor(current.getUsername());
            accountStatus.setText("当前是正版/外置账号「" + name + "」：用它开房时离线朋友进不来");
            accountStatus.setTextColor(0xfff4b860);
            switchOffline.setVisibility(View.VISIBLE);
            switchOffline.setText("一键切为同名离线身份「" + offlineName + "」");
        } else {
            String name = MultiplayerHelper.accountDisplayName(current);
            accountStatus.setText("当前是离线账号「" + name + "」：开房后正版和离线朋友都能加入");
            accountStatus.setTextColor(0xff4ade80);
            switchOffline.setVisibility(View.GONE);
        }
    }

    private void switchToOffline() {
        if (!launcherConfigReady()) {
            Toast.makeText(this, "账号还没加载，请先回首页进一次游戏库", Toast.LENGTH_LONG).show();
            return;
        }
        Account current = Accounts.getSelectedAccount();
        OfflineAccount offline = MultiplayerHelper.switchToSameNameOffline(current);
        refreshAccountBanner();
        String msg = getString(R.string.maple_mp_switched_offline_toast, offline.getUsername());
        status.setText(msg);
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
    }

    private void scanLocalLanPort() {
        if (tasks.isBusy()) return;
        status.setText("正在扫描本机已开放的局域网世界（约 3 秒）…");
        tasks.start(ticket -> {
            try (LanDiscovery discovery = ticket.track(new LanDiscovery())) {
                return discovery.discover(this, 3500);
            }
        }, 5000, (rooms, error) -> {
            if (error != null) {
                status.setText("未能自动检测到游戏端口，请手动填写游戏中显示的 5 位数字端口。");
                return;
            }
            if (rooms == null || rooms.isEmpty()) {
                status.setText("未检测到本机开放的世界。请先进入单人存档 → 点暂停 →「对局域网开放」后再试。");
                return;
            }
            LanRoom chosen = rooms.get(0);
            gamePort.setText(String.valueOf(chosen.address.port));
            if (hostIp.getText().toString().trim().isEmpty()) {
                String lanIp = firstPrivateIpv4();
                if (!lanIp.isEmpty()) hostIp.setText(lanIp);
            }
            status.setText("已自动填入游戏端口 " + chosen.address.port + "（" + chosen.title + "），现在可以直接点「开启手机房间」。");
        });
    }

    private static String firstPrivateIpv4() {
        try {
            Enumeration<NetworkInterface> networks = NetworkInterface.getNetworkInterfaces();
            while (networks != null && networks.hasMoreElements()) {
                NetworkInterface n = networks.nextElement();
                if (!n.isUp()) continue;
                Enumeration<InetAddress> all = n.getInetAddresses();
                while (all.hasMoreElements()) {
                    InetAddress a = all.nextElement();
                    if (a instanceof Inet4Address && !a.isLoopbackAddress() && OfflineIdentity.privateAddress(a)) {
                        return a.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    static int parsePort(String text, boolean listening) {
        String value = text.trim();
        if (listening && value.isEmpty()) return 0;
        if (value.matches("[0-9]{1,5}")) {
            int port = Integer.parseInt(value);
            if (port <= 65535 && (listening ? port == 0 || port >= 1024 : port >= 1)) return port;
        }
        throw new IllegalArgumentException(listening ? "监听端口可留空，或填 0、1024～65535"
                : "请填写游戏中显示的端口（1～65535）");
    }

    private void fieldError(EditText field, String message) {
        field.requestFocus();
        field.setError(message);
        status.setText(message);
    }

    private void showConnectionStatus() {
        android.view.inputmethod.InputMethodManager keyboard = getSystemService(android.view.inputmethod.InputMethodManager.class);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(scroll.getWindowToken(), 0);
        render(RoomService.state());
        scroll.smoothScrollTo(0, 0);
    }

    private void joinFromClipboard() {
        ClipboardManager clipboard = getSystemService(ClipboardManager.class);
        ClipData clip = clipboard == null ? null : clipboard.getPrimaryClip();
        CharSequence text = clip == null || clip.getItemCount() == 0 ? null : clip.getItemAt(0).getText();
        if (text == null || text.length() == 0) {
            status.setText("剪贴板没有房间码。请先复制以 MJ1- 开头的房间码。");
            return;
        }
        String extracted = MultiplayerHelper.extractInviteCode(text.toString());
        join(extracted.isEmpty() ? text.toString() : extracted, true);
    }

    private void join(String code) {
        join(code, false);
    }

    private void join(String code, boolean fromClipboard) {
        if (RoomService.state().running) {
            status.setText("已有联机任务，请先停止当前房间。");
            return;
        }
        final String normalized;
        try {
            normalized = RoomCode.decode(code).encode();
        } catch (java.io.IOException invalid) {
            if (fromClipboard) status.setText(invalid.getMessage());
            else fieldError(joinCode, invalid.getMessage());
            return;
        }
        if (!normalized.contentEquals(joinCode.getText())) joinCode.setText(normalized);
        lastAttempt = Attempt.JOIN;
        notifications();
        RoomService.join(this, normalized);
        showConnectionStatus();
    }
    private void notifications(){if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},77);}
    private void addresses(){if(tasks.isBusy())return;status.setText("读取本机网络地址，不查询外部服务…");tasks.start(t->{ArrayList<String> list=new ArrayList<>();Enumeration<NetworkInterface> networks=NetworkInterface.getNetworkInterfaces();while(networks!=null&&networks.hasMoreElements()){NetworkInterface n=networks.nextElement();if(!n.isUp())continue;Enumeration<InetAddress> all=n.getInetAddresses();while(all.hasMoreElements()){InetAddress a=all.nextElement();if(a.isLoopbackAddress()||a.isAnyLocalAddress()||a.isLinkLocalAddress()||a.isMulticastAddress()||a.getHostAddress().contains("%"))continue;list.add((OfflineIdentity.privateAddress(a)?"局域网候选：":"公网候选（未验证入站）：")+a.getHostAddress());}}return list;},5000,(list,error)->{if(error!=null){status.setText("无法读取地址，可手填网络分配的数字IP");return;}if(list.isEmpty()){status.setText("未找到可分享的本机地址；请连接Wi-Fi/热点或检查IPv6");return;}MapleVisuals.dialog(this).setTitle("选择地址候选").setItems(list.toArray(new String[0]),(d,n)->hostIp.setText(list.get(n).substring(list.get(n).indexOf('：')+1))).show();status.setText("候选仅来自本机接口，是否可从外部访问需由加入端验证。");});}
    void render(RoomService.State state) {
        if (state == renderedState) return;
        renderedState = state;
        stopButton.setEnabled(state.running);
        openRoom.setEnabled(!state.running);
        pasteRoom.setEnabled(!state.running);
        joinRoom.setEnabled(!state.running);
        preparing.setVisibility(state.running && !state.ready && state.localPort == 0 ? View.VISIBLE : View.GONE);
        retry.setText(lastAttempt == Attempt.HOST ? "按当前设置重新开房" : "重新连接房间");
        retry.setVisibility(!state.running && lastAttempt != null ? View.VISIBLE : View.GONE);
        if (!state.message.contentEquals(status.getText())) status.setText(state.message);
        invitation.setVisibility(state.ready ? View.VISIBLE : View.GONE);
        if (state.ready) {
            String summary = state.host ? "本机监听端口：" + state.localPort
                    : "游戏直接连接地址：127.0.0.1:" + state.localPort;
            String text = summary + "\n正在转发的连接：" + state.connections + "（不是玩家数）";
            if (!text.contentEquals(invitation.getText())) invitation.setText(text);
        }
        boolean canCopy = state.ready && (state.host ? !state.code.isEmpty() : state.localPort > 0);
        copy.setEnabled(canCopy);
        copy.setText(state.host ? "复制房间码" : "复制游戏连接地址");
        copy.setVisibility(canCopy ? View.VISIBLE : View.GONE);
    }
    private void game(){try{ActivityManager manager=(ActivityManager)getSystemService(ACTIVITY_SERVICE);for(ActivityManager.AppTask task:manager.getAppTasks()){ActivityManager.RecentTaskInfo info=task.getTaskInfo();if(info.id!=getTaskId()&&info.baseActivity!=null&&!info.baseActivity.getClassName().equals(RoomActivity.class.getName())){task.moveToFront();return;}}}catch(Exception ignored){}startActivity(new Intent(this,MapleHomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}
    @Override protected void onResume(){super.onResume();refreshAccountBanner();RoomService.observe(stateListener);}
    @Override protected void onPause(){RoomService.removeObserver(stateListener);tasks.cancel();super.onPause();}
    @Override protected void onDestroy(){tasks.close();super.onDestroy();}
    @Override protected void onSaveInstanceState(Bundle out){out.putString("hostIp",hostIp.getText().toString());out.putString("gamePort",gamePort.getText().toString());out.putString("roomPort",roomPort.getText().toString());super.onSaveInstanceState(out);}
}
