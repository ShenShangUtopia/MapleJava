package com.maplecraft;

import java.net.IDN;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.Locale;

/** Java server endpoint, including bracketed IPv6. No account or token data. */
public final class ServerAddress {
    public final String host;
    public final int port;
    public final boolean explicitPort;
    private final String endpointHost;

    private ServerAddress(String host, int port, String endpointHost, boolean explicitPort) {
        this.host = host;
        this.port = port;
        this.endpointHost = endpointHost;
        this.explicitPort = explicitPort;
    }
    public static ServerAddress parse(String text) {
        String input = text == null ? "" : text.trim();
        if (input.isEmpty() || input.matches("(?s).*[\\s/\\\\?#@].*")) throw new IllegalArgumentException("请输入服务器地址，例如 192.168.1.20:25565");
        String host; String port = "25565"; boolean explicit = false;
        if (input.startsWith("[")) {
            int close = input.indexOf(']');
            if (close < 2) throw new IllegalArgumentException("IPv6 地址格式不正确");
            host = input.substring(1, close);
            if (!host.contains(":")) throw new IllegalArgumentException("IPv6 地址格式不正确");
            String rest = input.substring(close + 1);
            if (!rest.isEmpty()) { if (!rest.startsWith(":")) throw new IllegalArgumentException("端口格式不正确"); port = rest.substring(1); explicit = true; }
        } else {
            int first = input.indexOf(':'), last = input.lastIndexOf(':');
            if (first >= 0 && first == last) { host = input.substring(0, first); port = input.substring(first + 1); explicit = true; }
            else host = input;
        }
        if (host.isEmpty() || !port.matches("[0-9]{1,5}")) throw new IllegalArgumentException("地址或端口不正确");
        int number = Integer.parseInt(port);
        if (number < 1 || number > 65535) throw new IllegalArgumentException("端口必须在 1～65535 之间");
        if (host.contains(":")) {
            int scopeStart = host.indexOf('%');
            String literal = host;
            String scope = "";
            if (scopeStart >= 0) {
                if (!host.substring(scopeStart + 1).matches("[\\p{L}\\p{N}_.~-]+"))
                    throw new IllegalArgumentException("IPv6 地址格式不正确");
                literal = host.substring(0, scopeStart);
                scope = host.substring(scopeStart);
            }
            try {
                new URI("minecraft", null, literal, -1, null, null, null);
                // Only resolve the validated numeric literal. The interface name may be absent on this device.
                String numeric = InetAddress.getByName(literal).getHostAddress();
                return new ServerAddress(host, number, "[" + numeric + scope + "]", explicit);
            } catch (URISyntaxException | UnknownHostException invalid) {
                throw new IllegalArgumentException("IPv6 地址格式不正确", invalid);
            }
        } else {
            try {
                host = IDN.toASCII(host, IDN.USE_STD3_ASCII_RULES).toLowerCase(Locale.ROOT);
            } catch (IllegalArgumentException invalid) {
                throw new IllegalArgumentException("服务器主机名格式不正确", invalid);
            }
            int nameLength = host.endsWith(".") ? host.length() - 1 : host.length();
            if (nameLength == 0 || nameLength > 253)
                throw new IllegalArgumentException("服务器主机名格式不正确");
        }
        return new ServerAddress(host, number, host, explicit);
    }

    @Override public boolean equals(Object other) {
        if (!(other instanceof ServerAddress)) return false;
        ServerAddress address = (ServerAddress) other;
        return port == address.port && endpointHost.equals(address.endpointHost) && usesSrv() == address.usesSrv();
    }

    @Override public int hashCode() { return 31 * (31 * endpointHost.hashCode() + port) + (usesSrv() ? 1 : 0); }

    /** Friend duplicate detection ignores how the default port was written, without changing DNS intent. */
    public boolean sameHostAndPort(ServerAddress other) {
        return other != null && port == other.port && endpointHost.equals(other.endpointHost);
    }

    public boolean isNumeric() { return host.contains(":") || host.matches("[0-9.]+"); }
    public boolean usesSrv() { return !explicitPort && !isNumeric() && !host.equals("localhost") && !host.endsWith(".localhost"); }
    /** Persist the user's omission of a domain port; old explicitly stored :25565 stays explicit. */
    public String inputString() { return usesSrv() ? host : toString(); }

    @Override
    public String toString() { return (host.contains(":") ? "[" + host + "]" : host) + ":" + port; }
}
