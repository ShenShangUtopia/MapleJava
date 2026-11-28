// Snapshot of pre-optimization source; benchmark only.
package com.maplecraft.before;
import com.maplecraft.RoomCode;

import javax.net.ssl.*;
import java.io.*;
import java.net.*;
import java.security.*;
import java.security.cert.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Direct, pinned TLS socket bridges. No DNS, STUN, rendezvous or relay service. */
public final class DirectRoom implements AutoCloseable {
    private static final int MAGIC=0x4d4a5031,OK=0x4d4a4f31;
    private final ServerSocket listener;
    private final RoomCode ticket;
    private final boolean host;
    private final int gamePort;
    private final Set<Socket> sockets=ConcurrentHashMap.newKeySet();
    private final Semaphore slots=new Semaphore(8);
    private final ThreadPoolExecutor workers=new ThreadPoolExecutor(0,24,20,TimeUnit.SECONDS,new SynchronousQueue<>(),r->{Thread t=new Thread(r,"maple-peer");t.setDaemon(true);return t;},new ThreadPoolExecutor.AbortPolicy());
    private final ScheduledExecutorService clock=Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"maple-room-expiry");t.setDaemon(true);return t;});
    private final AtomicBoolean closed=new AtomicBoolean();
    private DirectRoom(ServerSocket listener,RoomCode ticket,boolean host,int gamePort){this.listener=listener;this.ticket=ticket;this.host=host;this.gamePort=gamePort;Thread accept=new Thread(this::accept,"maple-room-accept");accept.setDaemon(true);accept.start();clock.schedule(this::close,Math.max(1,ticket.expires-System.currentTimeMillis()),TimeUnit.MILLISECONDS);}
    public static DirectRoom host(SSLContext tls,InetAddress advertised,int listenPort,int gamePort,String version,byte[] pin)throws IOException{
        if(gamePort<1||gamePort>65535)throw new IOException("游戏局域网端口不正确");
        byte[] zero=new byte[advertised.getAddress().length];SSLServerSocket server=(SSLServerSocket)tls.getServerSocketFactory().createServerSocket();
        try{server.setEnabledProtocols(modern(server.getSupportedProtocols()));server.bind(new InetSocketAddress(InetAddress.getByAddress(zero),listenPort),16);byte[] key=new byte[32];new SecureRandom().nextBytes(key);RoomCode ticket=new RoomCode(advertised,server.getLocalPort(),System.currentTimeMillis()+6L*60*60*1000,version,key,pin);return new DirectRoom(server,ticket,true,gamePort);}catch(Exception e){try{server.close();}catch(IOException ignored){}throw new IOException("无法监听房间端口，请检查端口是否占用或IP协议是否可用",e);}
    }
    public static DirectRoom guest(RoomCode ticket,int localPort)throws IOException{if(ticket.expires<=System.currentTimeMillis())throw new IOException("房间已过期");ServerSocket server=new ServerSocket();try{server.bind(new InetSocketAddress(InetAddress.getByAddress(new byte[]{127,0,0,1}),localPort),16);return new DirectRoom(server,ticket,false,0);}catch(IOException e){server.close();throw e;}}
    public RoomCode ticket(){return ticket;}public int localPort(){return listener.getLocalPort();}public boolean isClosed(){return closed.get();}public int connections(){return 8-slots.availablePermits();}
    private void accept(){while(!closed.get()){try{Socket incoming=listener.accept();if(!slots.tryAcquire()){incoming.close();continue;}sockets.add(incoming);try{workers.execute(()->connect(incoming));}catch(RejectedExecutionException full){sockets.remove(incoming);incoming.close();slots.release();}}catch(IOException end){if(!closed.get())close();}}}
    private void connect(Socket incoming){Socket other=null;boolean transferred=false;
        try{incoming.setTcpNoDelay(true);incoming.setSoTimeout(12000);
            if(ticket.expires<=System.currentTimeMillis())throw new IOException("房间已过期");
            if(host){SSLSocket tls=(SSLSocket)incoming;tls.startHandshake();DataInputStream in=new DataInputStream(tls.getInputStream());if(in.readInt()!=MAGIC)throw new IOException("连接协议不正确");byte[] secret=new byte[32];in.readFully(secret);if(!MessageDigest.isEqual(secret,ticket.secret()))throw new IOException("连接密钥不匹配");other=new Socket();sockets.add(other);other.connect(new InetSocketAddress(InetAddress.getByAddress(new byte[]{127,0,0,1}),gamePort),4000);new DataOutputStream(tls.getOutputStream()).writeInt(OK);tls.getOutputStream().flush();}
            else{SSLContext context=pinned(ticket.pin());SSLSocket remote=(SSLSocket)context.getSocketFactory().createSocket();other=remote;sockets.add(other);authenticate(remote,ticket);}
            other.setTcpNoDelay(true);other.setSoTimeout(0);incoming.setSoTimeout(0);Socket peer=other;AtomicBoolean done=new AtomicBoolean();
            Runnable cleanup=()->{if(done.compareAndSet(false,true)){closeSocket(incoming);closeSocket(peer);sockets.remove(incoming);sockets.remove(peer);slots.release();}};
            workers.execute(()->pump(peer,incoming,cleanup));transferred=true; pump(incoming,peer,cleanup);
        }catch(Exception ignored){/* No addresses, codes or credentials are logged. */}
        finally{if(!transferred){closeSocket(incoming);closeSocket(other);sockets.remove(incoming);if(other!=null)sockets.remove(other);slots.release();}}
    }
    private static void authenticate(SSLSocket remote,RoomCode ticket)throws IOException{
        if(ticket.expires<=System.currentTimeMillis())throw new IOException("房间码已过期");
        remote.setEnabledProtocols(modern(remote.getSupportedProtocols()));remote.setSoTimeout(12000);remote.connect(new InetSocketAddress(ticket.address,ticket.port),6000);remote.startHandshake();DataOutputStream out=new DataOutputStream(remote.getOutputStream());out.writeInt(MAGIC);out.write(ticket.secret());out.flush();if(new DataInputStream(remote.getInputStream()).readInt()!=OK)throw new IOException("房间连接未确认");
    }
    public static void verify(RoomCode ticket)throws IOException{verify(ticket,s->{});}
    public static void verify(RoomCode ticket,java.util.function.Consumer<Socket> tracking)throws IOException{
        try(SSLSocket socket=(SSLSocket)pinned(ticket.pin()).getSocketFactory().createSocket()){tracking.accept(socket);authenticate(socket,ticket);}catch(GeneralSecurityException e){throw new IOException("无法初始化房间证书校验",e);}
    }
    private static String[] modern(String[] supported){return Arrays.stream(supported).filter(p->p.equals("TLSv1.2")||p.equals("TLSv1.3")).toArray(String[]::new);}
    private static void pump(Socket from,Socket to,Runnable cleanup){try{byte[] buffer=new byte[16384];InputStream in=from.getInputStream();OutputStream out=to.getOutputStream();int n;while((n=in.read(buffer))>=0){if(n>0){out.write(buffer,0,n);out.flush();}}}catch(IOException ignored){}finally{cleanup.run();}}
    private static void closeSocket(Socket s){if(s!=null){try{s.setSoTimeout(1000);}catch(Exception ignored){}try{s.close();}catch(IOException ignored){}}}
    public static SSLContext pinned(byte[] pin)throws GeneralSecurityException{
        SSLContext tls=SSLContext.getInstance("TLS");tls.init(null,new TrustManager[]{new X509TrustManager(){public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}public void checkClientTrusted(X509Certificate[] c,String a)throws CertificateException{throw new CertificateException("不接受客户端证书");}public void checkServerTrusted(X509Certificate[] chain,String a)throws CertificateException{try{if(chain==null||chain.length==0||!MessageDigest.isEqual(MessageDigest.getInstance("SHA-256").digest(chain[0].getEncoded()),pin))throw new CertificateException("房间证书不匹配");chain[0].checkValidity();}catch(GeneralSecurityException e){throw new CertificateException("房间证书校验失败",e);}}}},new SecureRandom());return tls;
    }
    @Override public void close(){if(closed.compareAndSet(false,true)){try{listener.close();}catch(IOException ignored){}Socket[] pending=sockets.toArray(new Socket[0]);sockets.clear();workers.shutdownNow();clock.shutdownNow();Thread cleanup=new Thread(()->{for(Socket s:pending){try{s.setSoLinger(true,0);}catch(Exception ignored){}closeSocket(s);}},"maple-room-close");cleanup.setDaemon(true);cleanup.start();}}
}
