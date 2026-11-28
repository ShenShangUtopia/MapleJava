package com.maplecraft;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.zip.CRC32;

/** A self-contained invitation, never a lookup key for an external directory. */
public final class RoomCode {
    public final InetAddress address;
    public final int port;
    public final long expires;
    public final String version;
    private final byte[] secret, pin;
    public RoomCode(InetAddress address,int port,long expires,String version,byte[] secret,byte[] pin){
        if(address.isAnyLocalAddress()||address.isMulticastAddress()||address.isLinkLocalAddress()||port<1||port>65535||secret.length!=32||pin.length!=32)throw new IllegalArgumentException("房间地址或连接参数不正确");
        this.address=address;this.port=port;this.expires=expires;this.version=version==null?"":version;this.secret=secret.clone();this.pin=pin.clone();
    }
    public byte[] secret(){return secret.clone();}public byte[] pin(){return pin.clone();}
    public static InetAddress literal(String text)throws IOException{
        String value=text.trim();if(value.startsWith("[")&&value.endsWith("]"))value=value.substring(1,value.length()-1);
        if(value.contains(":")){if(!value.matches("[0-9a-fA-F:.]+"))throw new IOException("只接受数字IP地址，不使用域名或外部地址查询");return InetAddress.getByName(value);}
        String[] parts=value.split("\\.",-1);if(parts.length!=4)throw new IOException("请输入IPv4或IPv6数字地址");byte[] raw=new byte[4];
        for(int n=0;n<4;n++){if(!parts[n].matches("[0-9]{1,3}"))throw new IOException("IPv4地址不正确");int v=Integer.parseInt(parts[n]);if(v>255)throw new IOException("IPv4地址不正确");raw[n]=(byte)v;}return InetAddress.getByAddress(raw);
    }
    public String encode()throws IOException{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();DataOutputStream out=new DataOutputStream(bytes);byte[] host=address.getAddress(),v=version.getBytes(StandardCharsets.UTF_8);if(v.length>48)v=new byte[0];
        out.writeByte(1);out.writeByte(host.length);out.write(host);out.writeShort(port);out.writeLong(expires);out.write(secret);out.write(pin);out.writeByte(v.length);out.write(v);out.flush();CRC32 crc=new CRC32();crc.update(bytes.toByteArray());out.writeInt((int)crc.getValue());return "MJ1-"+Base64.getUrlEncoder().withoutPadding().encodeToString(bytes.toByteArray());
    }
    public static RoomCode decode(String input)throws IOException{
        if (input == null || input.length() > 1024) throw new IOException("房间码过长或为空");
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (!Character.isWhitespace(c) && !Character.isSpaceChar(c)) text.append(c);
        }
        if (text.length() > 300 || text.indexOf("MJ1-") != 0) throw new IOException("房间码格式不正确");
        try {
            byte[] raw = Base64.getUrlDecoder().decode(text.substring(4));
            if (raw.length < 85) throw new IOException("房间码不完整，请重新复制");
            CRC32 crc = new CRC32();
            crc.update(raw, 0, raw.length - Integer.BYTES);
            DataInputStream checksum = new DataInputStream(new ByteArrayInputStream(raw, raw.length - Integer.BYTES, Integer.BYTES));
            if (checksum.readInt() != (int) crc.getValue()) throw new IOException("房间码校验失败，请重新复制");

            DataInputStream in = new DataInputStream(new ByteArrayInputStream(raw, 0, raw.length - Integer.BYTES));
            if (in.readUnsignedByte() != 1) throw new IOException("不支持的房间码版本");
            int size = in.readUnsignedByte();
            if (size != 4 && size != 16) throw new IOException("地址格式不正确");
            byte[] host = new byte[size];
            in.readFully(host);
            int port = in.readUnsignedShort();
            long expires = in.readLong();
            byte[] secret = new byte[32], pin = new byte[32];
            in.readFully(secret);
            in.readFully(pin);
            int count = in.readUnsignedByte();
            if (count > 48 || in.available() != count) throw new IOException("房间码长度不正确");
            byte[] version = new byte[count];
            in.readFully(version);

            long now = System.currentTimeMillis();
            if (expires <= now) throw new IOException("房间码已过期，请核对设备时间或向房主索取新的房间码");
            if (expires - now > 24L * 60 * 60 * 1000) throw new IOException("房间码有效期异常，请核对双方设备时间后重新复制");
            return new RoomCode(InetAddress.getByAddress(host), port, expires, new String(version, StandardCharsets.UTF_8), secret, pin);
        } catch (EOFException truncated) {
            throw new IOException("房间码不完整，请重新复制");
        } catch (IllegalArgumentException invalid) {
            throw new IOException("房间码格式不正确，请重新复制");
        }
    }
    @Override public String toString(){return "RoomCode[redacted]";}
}
