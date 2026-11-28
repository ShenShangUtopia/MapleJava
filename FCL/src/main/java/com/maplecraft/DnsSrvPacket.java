package com.maplecraft;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Small bounded DNS wire codec. Only the queried owner/CNAME chain may supply SRV answers. */
public final class DnsSrvPacket {
    private DnsSrvPacket() { }
    public static byte[] query(String name,int id)throws IOException {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream(); DataOutputStream out=new DataOutputStream(bytes);
        out.writeShort(id);out.writeShort(0x100);out.writeShort(1);out.writeShort(0);out.writeShort(0);out.writeShort(0);
        String plain=strip(name); if(plain.length()>253)throw new IOException("DNS name too long");
        for(String label:plain.split("\\.",-1)) {
            byte[] b=label.getBytes(StandardCharsets.US_ASCII);
            if(b.length<1||b.length>63)throw new IOException("Invalid DNS label");
            out.writeByte(b.length);out.write(b);
        }
        out.writeByte(0);out.writeShort(33);out.writeShort(1);return bytes.toByteArray();
    }
    public static boolean truncated(byte[] packet){return packet.length>=4&&(packet[2]&2)!=0;}
    public static List<ServerResolver.Srv> answers(byte[] packet,String question,int expectedId)throws IOException {
        if(packet.length<12||packet.length>65535)throw new IOException("Invalid DNS size");
        Reader r=new Reader(packet);int id=r.u16(),flags=r.u16(),qd=r.u16(),an=r.u16(),ns=r.u16(),ar=r.u16();
        if((expectedId>=0&&expectedId!=id)||(flags&0x8000)==0||(flags&0x7800)!=0||qd!=1||an+ns+ar>256)
            throw new IOException("Invalid DNS response header");
        if(truncated(packet))throw new IOException("Truncated DNS answer");
        if(!strip(question).equalsIgnoreCase(r.name())||r.u16()!=33||r.u16()!=1)throw new IOException("DNS question mismatch");
        int code=flags&15;
        if(code!=0&&code!=3)throw new IOException("DNS response error "+code);
        List<Record> records=new ArrayList<>();
        for(int n=0;n<an+ns+ar;n++) {
            String owner=r.name(); int type=r.u16(),clazz=r.u16();r.u16();r.u16();int length=r.u16();int end=r.pos+length;
            if(end>packet.length)throw new IOException("DNS RDATA outside packet");
            if(n<an&&clazz==1&&type==33) {
                if(length<7)throw new IOException("Short SRV record");
                int priority=r.u16(),weight=r.u16(),port=r.u16();String target=r.name();
                if(r.pos!=end)throw new IOException("SRV RDATA length mismatch");
                records.add(new Record(owner,null,new ServerResolver.Srv(priority,weight,port,target.isEmpty()?".":target)));
            } else if(n<an&&clazz==1&&type==5) {
                String alias=r.name();if(r.pos!=end)throw new IOException("CNAME length mismatch");
                records.add(new Record(owner,alias,null));
            }
            r.pos=end;
        }
        if(code==3)return Collections.emptyList();
        Set<String> owners=new HashSet<>();owners.add(strip(question).toLowerCase(Locale.ROOT));
        for(int n=0;n<8;n++) {boolean changed=false;for(Record rr:records)if(rr.alias!=null&&owners.contains(rr.owner.toLowerCase(Locale.ROOT)))changed|=owners.add(rr.alias.toLowerCase(Locale.ROOT));if(!changed)break;}
        List<ServerResolver.Srv> result=new ArrayList<>();
        for(Record rr:records)if(rr.srv!=null&&owners.contains(rr.owner.toLowerCase(Locale.ROOT)))result.add(rr.srv);
        return result;
    }
    private static String strip(String name){return name.endsWith(".")?name.substring(0,name.length()-1):name;}
    private static final class Record {
        final String owner,alias;final ServerResolver.Srv srv;
        Record(String owner,String alias,ServerResolver.Srv srv){this.owner=owner;this.alias=alias;this.srv=srv;}
    }
    private static final class Reader {
        final byte[] bytes;int pos;
        Reader(byte[] b){bytes=b;}
        int u16()throws IOException{if(pos+2>bytes.length)throw new EOFException();return ((bytes[pos++]&255)<<8)|(bytes[pos++]&255);}
        String name()throws IOException {
            StringBuilder name=new StringBuilder();int cursor=pos,after=-1,hops=0,length=0;
            while(true) {
                if(cursor>=bytes.length||++hops>128)throw new IOException("Invalid DNS name compression");
                int count=bytes[cursor++]&255;
                if((count&192)==192) {
                    if(cursor>=bytes.length)throw new EOFException();int next=((count&63)<<8)|(bytes[cursor++]&255);
                    if(after<0)after=cursor;cursor=next;continue;
                }
                if((count&192)!=0||count>63||cursor+count>bytes.length)throw new IOException("Invalid DNS name");
                if(count==0){pos=after<0?cursor:after;return name.toString();}
                if((length+=count+1)>254)throw new IOException("DNS name too long");
                if(name.length()>0)name.append('.');
                for(int n=0;n<count;n++){int c=bytes[cursor++]&255;if(c<33||c>126||c=='.')throw new IOException("Invalid DNS label bytes");name.append((char)c);}
            }
        }
    }
}
