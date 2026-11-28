package com.maplecraft;

import java.net.InetAddress;
import java.util.regex.*;

public final class LanRoom {
    private static final Pattern MESSAGE = Pattern.compile("\\[MOTD\\](.{0,512}?)\\[/MOTD\\]\\[AD\\]([0-9]{1,5})\\[/AD\\]", Pattern.DOTALL);
    public final String title;
    public final ServerAddress address;
    private LanRoom(String title, ServerAddress address) { this.title = title; this.address = address; }
    public static LanRoom parse(String text, InetAddress sender) {
        Matcher matcher = MESSAGE.matcher(text);
        if (!matcher.matches() || !OfflineIdentity.privateAddress(sender)) return null;
        try {
            int port = Integer.parseInt(matcher.group(2)); if (port < 1 || port > 65535) return null;
            String host = sender.getHostAddress(); if (host == null) return null;
            ServerAddress address = ServerAddress.parse((host.contains(":") ? "[" + host + "]" : host) + ":" + port);
            String title = matcher.group(1).replaceAll("[\\p{Cntrl}&&[^\\n]]", "").trim();
            return new LanRoom(title.isEmpty() ? "局域网房间" : title, address);
        } catch (IllegalArgumentException e) { return null; }
    }
    @Override public String toString() { return title + "\n" + address; }
}
