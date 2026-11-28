package com.maplecraft;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

/** API26-28 DNS transport; shared with loopback packet-loss tests without changing system DNS. */
final class LegacyDns {
    interface Binder {
        void bind(DatagramSocket socket)throws IOException;
        void bind(Socket socket)throws IOException;
    }
    static final Binder DIRECT=new Binder(){public void bind(DatagramSocket s){}public void bind(Socket s){}};
    static List<ServerResolver.Srv> query(String name,List<InetSocketAddress> servers,Binder binder,int budgetMillis)throws IOException {
        if(servers.isEmpty())throw new UnknownHostException("没有可用的系统 DNS");
        int id=ThreadLocalRandom.current().nextInt(65536);byte[] question=DnsSrvPacket.query(name,id);
        long end=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(budgetMillis);IOException failure=null;
        for(int n=0;n<servers.size();n++) {
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("SRV 查询已取消");
            long remaining=end-System.nanoTime();if(remaining<=0)break;
            // A silent first server must leave a fair slice for each remaining configured server.
            long attemptEnd=System.nanoTime()+remaining/(servers.size()-n);
            InetSocketAddress server=servers.get(n);
            try(DatagramSocket socket=new DatagramSocket(null)) {
                binder.bind(socket);socket.connect(server);socket.setSoTimeout(timeout(attemptEnd));
                socket.send(new DatagramPacket(question,question.length));
                byte[] buffer=new byte[4096];DatagramPacket reply=new DatagramPacket(buffer,buffer.length);socket.receive(reply);
                byte[] bytes=Arrays.copyOf(buffer,reply.getLength());
                if(DnsSrvPacket.truncated(bytes))bytes=tcp(binder,server,question,attemptEnd);
                return DnsSrvPacket.answers(bytes,name,id);
            }catch(IOException failed){failure=failed;}
        }
        throw failure==null?new SocketTimeoutException("SRV 查询超时"):failure;
    }
    private static int timeout(long end)throws SocketTimeoutException {
        long remaining=end-System.nanoTime();if(remaining<=0)throw new SocketTimeoutException("SRV 查询超时");
        return (int)Math.max(1,Math.min(Integer.MAX_VALUE,TimeUnit.NANOSECONDS.toMillis(remaining)));
    }
    private static byte[] tcp(Binder binder,InetSocketAddress server,byte[] question,long end)throws IOException {
        try(Socket socket=new Socket()) {
            binder.bind(socket);socket.connect(server,timeout(end));
            DataOutputStream out=new DataOutputStream(socket.getOutputStream());out.writeShort(question.length);out.write(question);out.flush();
            byte[] length=read(socket,2,end);int count=((length[0]&255)<<8)|(length[1]&255);
            return read(socket,count,end);
        }
    }
    private static byte[] read(Socket socket,int count,long end)throws IOException {
        byte[] bytes=new byte[count];int done=0;InputStream in=socket.getInputStream();
        while(done<count){socket.setSoTimeout(timeout(end));int n=in.read(bytes,done,count-done);if(n<0)throw new EOFException();done+=n;}
        return bytes;
    }
}
