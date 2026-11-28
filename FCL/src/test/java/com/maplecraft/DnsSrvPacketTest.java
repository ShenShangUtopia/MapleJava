package com.maplecraft;
import org.junit.Test;
import java.io.*;
import java.util.*;
import static org.junit.Assert.*;

public class DnsSrvPacketTest {
    private static final String Q="_minecraft._tcp.play.example";
    private void name(DataOutputStream out,String name)throws IOException {
        if(!name.equals("."))for(String label:name.split("\\.")){out.writeByte(label.length());out.writeBytes(label);}out.writeByte(0);
    }
    private byte[] srv(String owner,String target,int priority,int weight,int port)throws IOException {
        ByteArrayOutputStream data=new ByteArrayOutputStream();DataOutputStream r=new DataOutputStream(data);
        r.writeShort(priority);r.writeShort(weight);r.writeShort(port);name(r,target);
        return rr(owner,33,data.toByteArray());
    }
    private byte[] rr(String owner,int type,byte[] data)throws IOException {
        ByteArrayOutputStream b=new ByteArrayOutputStream();DataOutputStream out=new DataOutputStream(b);name(out,owner);
        out.writeShort(type);out.writeShort(1);out.writeInt(60);out.writeShort(data.length);out.write(data);return b.toByteArray();
    }
    private byte[] reply(int flags,byte[]...records)throws IOException {
        byte[] header=DnsSrvPacket.query(Q,42);header[2]=(byte)(flags>>8);header[3]=(byte)flags;header[6]=0;header[7]=(byte)records.length;
        ByteArrayOutputStream b=new ByteArrayOutputStream();b.write(header);for(byte[] rr:records)b.write(rr);return b.toByteArray();
    }
    @Test public void readsUnsignedPriorityWeightAndPort()throws Exception {
        var records=DnsSrvPacket.answers(reply(0x8180,srv(Q,"node.example",65535,40000,65535)),Q,42);
        assertEquals(1,records.size());assertEquals(65535,records.get(0).priority);assertEquals(40000,records.get(0).weight);
        assertEquals(65535,records.get(0).port);assertEquals("node.example",records.get(0).target);
    }
    @Test public void negativeAndEmptyAnswersRemainEmpty()throws Exception {
        assertTrue(DnsSrvPacket.answers(reply(0x8183),Q,42).isEmpty());assertTrue(DnsSrvPacket.answers(reply(0x8180),Q,42).isEmpty());
        assertEquals(".",DnsSrvPacket.answers(reply(0x8180,srv(Q,".",0,0,0)),Q,42).get(0).target);
    }
    @Test public void unrelatedAnswersCannotRedirectTheQuery()throws Exception {
        assertTrue(DnsSrvPacket.answers(reply(0x8180,srv("_minecraft._tcp.other.example","wrong.example",0,0,25565)),Q,42).isEmpty());
    }
    @Test public void cnameAliasesMaySupplyTheSrvAnswer()throws Exception {
        ByteArrayOutputStream alias=new ByteArrayOutputStream();name(new DataOutputStream(alias),"alias.example");
        var result=DnsSrvPacket.answers(reply(0x8180,srv("alias.example","target.example",0,1,25000),rr(Q,5,alias.toByteArray())),Q,42);
        assertEquals(1,result.size());assertEquals("target.example",result.get(0).target);
    }
    @Test public void rejectsWrongTransactionQuestionErrorsAndTruncation()throws Exception {
        byte[] data=reply(0x8180,srv(Q,"node.example",0,0,25565));
        assertThrows(IOException.class,()->DnsSrvPacket.answers(data,Q,43));
        assertThrows(IOException.class,()->DnsSrvPacket.answers(data,"_minecraft._tcp.other.example",42));
        assertThrows(IOException.class,()->DnsSrvPacket.answers(reply(0x8182),Q,42));
        byte[] truncated=reply(0x8380);assertTrue(DnsSrvPacket.truncated(truncated));assertThrows(IOException.class,()->DnsSrvPacket.answers(truncated,Q,42));
        assertThrows(IOException.class,()->DnsSrvPacket.answers(Arrays.copyOf(data,data.length-1),Q,42));
    }
    @Test public void compressedNamesWorkButCompressionLoopsAreRejected()throws Exception {
        byte[] q=DnsSrvPacket.query(Q,42);q[2]=(byte)0x81;q[3]=(byte)0x80;q[7]=1;
        ByteArrayOutputStream b=new ByteArrayOutputStream();b.write(q);DataOutputStream out=new DataOutputStream(b);
        out.writeShort(0xc00c);out.writeShort(33);out.writeShort(1);out.writeInt(60);out.writeShort(8);
        out.writeShort(0);out.writeShort(1);out.writeShort(25565);out.writeShort(0xc00c);
        assertEquals(Q,DnsSrvPacket.answers(b.toByteArray(),Q,42).get(0).target);
        byte[] loop=b.toByteArray();int pointer=loop.length-2;loop[pointer]=(byte)(0xc0|(pointer>>8));loop[pointer+1]=(byte)pointer;
        assertThrows(IOException.class,()->DnsSrvPacket.answers(loop,Q,42));
    }
}
