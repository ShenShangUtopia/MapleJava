package com.maplecraft;

import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Private-LAN account helper; it does not authenticate against Microsoft. */
public final class OfflineIdentity {
    private OfflineIdentity() { }
    public static String name(String input) {
        String value = input == null ? "" : input.trim();
        if (!value.matches("[A-Za-z0-9_]{3,16}")) throw new IllegalArgumentException("昵称需为3～16位英文字母、数字或下划线");
        return value;
    }
    public static UUID uuid(String name) { return UUID.nameUUIDFromBytes(("OfflinePlayer:" + name(name)).getBytes(StandardCharsets.UTF_8)); }
    public static boolean privateAddress(InetAddress address) {
        byte[] raw = address.getAddress();
        return address.isLoopbackAddress() || address.isSiteLocalAddress() || address.isLinkLocalAddress() || (raw.length == 16 && (raw[0] & 0xfe) == 0xfc);
    }
    public static ServerAddress localEndpoint(String input) throws java.io.IOException {
        ServerAddress result = ServerAddress.parse(input);
        for (InetAddress address : InetAddress.getAllByName(result.host)) if (!privateAddress(address)) throw new IllegalArgumentException("离线局域网入口仅接受本机或私有网络地址；公网地址请使用普通服务器入口");
        return result;
    }
}
