package com.maplecraft;

import androidx.annotation.Nullable;

import com.tungsten.fcl.setting.Accounts;
import com.tungsten.fcl.terracotta.TerracottaState;
import com.tungsten.fclcore.auth.Account;
import com.tungsten.fclcore.auth.offline.OfflineAccount;
import com.tungsten.fclcore.auth.offline.OfflineAccountFactory;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.net.ssl.SSLHandshakeException;

/**
 * 联机身份切换、邀请码清洗与可读错误诊断工具。
 * 遵循原版机制：不绕过正版验证；房主使用离线身份开房时，正版与离线玩家均可加入。
 */
public final class MultiplayerHelper {

    private static final Pattern MJ1_EXTRACT = Pattern.compile("(MJ1-[A-Za-z0-9_\\-+/=]{12,})");
    private static final Pattern TERRACOTTA_EXTRACT = Pattern.compile("([A-Za-z0-9]{1,4}/[A-Za-z0-9\\-]{6,})");

    private MultiplayerHelper() {
    }

    /** 当前账号是否为正版或外置登录账号（开局域网时会校验正版会话，导致离线朋友无法加入） */
    public static boolean isOnlineAccount(@Nullable Account account) {
        return account != null && !(account instanceof OfflineAccount);
    }

    /** 返回账号显示名，缺失时返回「未选择账号」 */
    public static String accountDisplayName(@Nullable Account account) {
        if (account == null) return "未选择账号";
        String name = account.getUsername();
        return (name == null || name.trim().isEmpty()) ? "未命名账号" : name.trim();
    }

    /**
     * 将任意用户名规范化为合法的 3~16 位离线昵称（[A-Za-z0-9_]）。
     */
    public static String offlineNameFor(@Nullable String rawName) {
        String base = rawName == null ? "" : rawName.trim().replaceAll("[^A-Za-z0-9_]", "");
        if (base.length() > 16) {
            base = base.substring(0, 16);
        }
        if (base.length() < 3) {
            base = (base + "Player").substring(0, Math.min(16, Math.max(3, (base + "Player").length())));
        }
        return base;
    }

    /**
     * 查找或创建同名离线账号并设为当前选中账号。
     * 注意：若游戏进程已在运行中，切换后需重启游戏进入世界生效。
     */
    public static OfflineAccount switchToSameNameOffline(@Nullable Account current) {
        String desired = offlineNameFor(current == null ? null : current.getUsername());
        for (Account existing : Accounts.getAccounts()) {
            if (existing instanceof OfflineAccount offline
                    && desired.equalsIgnoreCase(offline.getUsername())) {
                Accounts.setSelectedAccount(offline);
                return offline;
            }
        }
        OfflineAccount created = Accounts.FACTORY_OFFLINE.create(
                desired, OfflineAccountFactory.getUUIDFromUserName(desired));
        Accounts.addAccount(created);
        Accounts.setSelectedAccount(created);
        return created;
    }

    /**
     * 从剪贴板或聊天消息中清洗/提取邀请码（去除全角空格、换行、前后说明文字）。
     * 若未匹配到带前缀的邀请码，返回去除空白后的原串交由具体解析器校验。
     */
    public static String extractInviteCode(@Nullable String raw) {
        if (raw == null) return "";
        String trimmed = raw.replaceAll("[\\s\\u3000\\u00A0\\u200B\\u202F]+", " ").trim();
        if (trimmed.isEmpty()) return "";
        Matcher mj = MJ1_EXTRACT.matcher(trimmed);
        if (mj.find()) {
            return mj.group(1);
        }
        Matcher tc = TERRACOTTA_EXTRACT.matcher(trimmed);
        if (tc.find()) {
            return tc.group(1);
        }
        return trimmed.replace(" ", "");
    }

    /**
     * 将陶瓦联机异常翻译为小白可懂的中文原因与下一步建议。
     */
    public static String describeTerracottaError(@Nullable TerracottaState.Exception.Type type, boolean host) {
        if (type == null) {
            return "联机出现未知异常，请点「重新连接」重试；若反复失败可导出日志反馈。";
        }
        switch (type) {
            case PING_HOST_FAIL:
                return "连不上房主：请确认房主已进入世界并点「对局域网开放」，且双方网络畅通。若对方是正版房主，离线账号会被拦截，请让房主切为同名离线身份重新开房。";
            case PING_HOST_RST:
                return "与房主的连接已断开：可能是房主退出了世界，或当前网络波动。可以点「重新连接」尝试恢复。";
            case PING_SERVER_RST:
                return "本机世界已关闭：检测到你退出了存档，房间已自动停止。重新进存档并点「对局域网开放」后即可重新开房。";
            case HOST_ET_CRASH:
                return "开房通道异常退出：可能是系统后台限制或网络切换导致。请点「重新连接」重试，并确认已授予 VPN 权限。";
            case GUEST_ET_CRASH:
                return "加入通道异常退出：可能是系统后台限制或 VPN 权限被回收。请点「重新连接」重试。";
            case SCAFFOLDING_INVALID_RESPONSE:
                return "房主返回数据不兼容：请确认房主使用的是兼容的联机工具（枫叶 Java / HMCL / PCL CE），并重新获取最新邀请码。";
            default:
                return host
                        ? "房间状态异常，请确认存档仍处于「对局域网开放」后点「重新连接」。"
                        : "连接异常，请核对邀请码和网络后点「重新连接」。";
        }
    }

    /**
     * 将直连房间准备/连接过程中的底层异常翻译为清晰中文提示。
     */
    public static String describeDirectRoomError(@Nullable Throwable failure, boolean host, String fallback) {
        if (failure == null) return fallback;
        Throwable root = failure;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        String msg = root.getMessage() == null ? "" : root.getMessage().toLowerCase(Locale.ROOT);
        if (host) {
            if (root instanceof ConnectException || msg.contains("refused")) {
                return "本机游戏端口未开放：请先进入单人世界，按暂停键点「对局域网开放」，核对端口后再开房。";
            }
            if (root instanceof SocketTimeoutException || msg.contains("timed out")) {
                return "检测本机游戏端口超时：请确认世界正在运行且没有卡死，然后重试。";
            }
            return fallback;
        }
        if (root instanceof UnknownHostException) {
            return "无法解析房主地址：请确认已连接网络，并向房主索取新的房间码。";
        }
        if (root instanceof SSLHandshakeException) {
            return "安全校验未通过：房间码可能已失效或不是当前房间，请向房主重新复制房间码。";
        }
        if (root instanceof SocketTimeoutException || msg.contains("timed out")) {
            return "连接房主超时：双方可能不在同一 Wi-Fi，或路由器/运营商拦住了直连。跨网联机建议改用游戏内「跨网联机（陶瓦）」。";
        }
        if (root instanceof ConnectException || msg.contains("refused")) {
            return "连不上房主房间：房主可能还没开房、已关闭房间，或路由器未放行端口。若房主是正版账号，离线朋友也会被拒，请让房主切为离线身份重开。";
        }
        return fallback;
    }
}
