package com.maplecraft;

import javax.net.ssl.*;
import java.io.*;
import java.lang.reflect.Method;
import java.net.*;
import java.security.*;
import java.security.cert.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Direct, pinned TLS socket bridges. No DNS, STUN, rendezvous or relay service. */
public final class DirectRoom implements AutoCloseable {
    private static final int MAGIC=0x4d4a5031,OK=0x4d4a4f31;
    private static final int MAX_CONNECTIONS = 8;
    private static final String GAME_HOST = "127.0.0.1";
    private static final int HANDSHAKE_MS = 12_000;
    private static final int FRAME_BYTES = 16_382;
    private static final long HALF_CLOSE_DRAIN_MS = 30_000;
    private static final String FRAMED_PROTOCOL = "maple-room/2";
    // Java 11 exposes ALPN. Android provides the same public methods starting with API 29.
    private static final Method SET_APPLICATION_PROTOCOLS = alpnMethod(
            SSLParameters.class, "setApplicationProtocols", String[].class);
    private static final Method GET_APPLICATION_PROTOCOL = alpnMethod(SSLSocket.class, "getApplicationProtocol");
    private static final ScheduledThreadPoolExecutor HANDSHAKE_DEADLINES = handshakeDeadlines();
    private final ServerSocket listener;
    private final RoomCode ticket;
    private final boolean host;
    private final int gamePort;
    private final SSLSocketFactory clientSockets;
    private final Set<Socket> sockets = new HashSet<>();
    private final Semaphore slots=new Semaphore(MAX_CONNECTIONS);
    private final ThreadPoolExecutor workers=new ThreadPoolExecutor(0,24,5,TimeUnit.SECONDS,new SynchronousQueue<>(),r->{Thread t=new Thread(r,"maple-peer");t.setDaemon(true);return t;},new ThreadPoolExecutor.AbortPolicy());
    private final ScheduledThreadPoolExecutor clock = new ScheduledThreadPoolExecutor(1, task -> {
        Thread thread = new Thread(task, "maple-room-expiry");
        thread.setDaemon(true);
        return thread;
    });
    private final AtomicBoolean closed=new AtomicBoolean();
    private final AtomicBoolean pathCheckQueued = new AtomicBoolean();
    private volatile boolean reachable = true;
    private volatile Runnable observer;
    private volatile int consecutiveFailures;
    private long healthIdleMs;
    private long healthRetryMs;
    private long recoveryDelayMs;
    private ScheduledFuture<?> healthCheck;

    private static ScheduledThreadPoolExecutor handshakeDeadlines() {
        ScheduledThreadPoolExecutor timer = new ScheduledThreadPoolExecutor(1, task -> {
            Thread thread = new Thread(task, "maple-handshake-deadline");
            thread.setDaemon(true);
            return thread;
        });
        timer.setRemoveOnCancelPolicy(true);
        timer.setKeepAliveTime(30, TimeUnit.SECONDS);
        timer.allowCoreThreadTimeOut(true);
        return timer;
    }

    private DirectRoom(ServerSocket listener, RoomCode ticket, boolean host, int gamePort,
                       SSLSocketFactory clientSockets) {
        this.clientSockets = clientSockets;
        this.listener = listener;
        this.ticket = ticket;
        this.host = host;
        this.gamePort = gamePort;
        clock.setRemoveOnCancelPolicy(true);
        clock.schedule(this::close, Math.max(1, ticket.expires - System.currentTimeMillis()), TimeUnit.MILLISECONDS);
        Thread accept = new Thread(this::accept, "maple-room-accept");
        accept.setDaemon(true);
        accept.start();
    }
    public static DirectRoom host(SSLContext tls,InetAddress advertised,int listenPort,int gamePort,String version,byte[] pin)throws IOException{
        if(gamePort<1||gamePort>65535)throw new IOException("游戏局域网端口不正确");
        byte[] zero=new byte[advertised.getAddress().length];SSLServerSocket server=(SSLServerSocket)tls.getServerSocketFactory().createServerSocket();
        try {
            server.setEnabledProtocols(modern(server.getSupportedProtocols()));
            server.setEnabledCipherSuites(roomCipherSuites(server.getSupportedCipherSuites()));
            server.bind(new InetSocketAddress(InetAddress.getByAddress(zero), listenPort), 16);
            byte[] key = new byte[32];
            new SecureRandom().nextBytes(key);
            RoomCode ticket = new RoomCode(advertised, server.getLocalPort(),
                    System.currentTimeMillis() + 6L * 60 * 60 * 1000, version, key, pin);
            return new DirectRoom(server, ticket, true, gamePort, null);
        } catch (IOException | RuntimeException e) {
            try { server.close(); } catch (IOException ignored) {}
            throw new IOException("无法监听房间端口，请检查端口或加密支持", e);
        }
    }
    public static DirectRoom guest(RoomCode ticket,int localPort)throws IOException{if(ticket.expires<=System.currentTimeMillis())throw new IOException("房间已过期");final SSLSocketFactory clientSockets;try{clientSockets=pinned(ticket.pin()).getSocketFactory();}catch(GeneralSecurityException e){throw new IOException("无法初始化房间证书校验",e);}ServerSocket server=new ServerSocket();try{server.bind(new InetSocketAddress(InetAddress.getByAddress(new byte[]{127,0,0,1}),localPort),16);return new DirectRoom(server,ticket,false,0,clientSockets);}catch(IOException e){server.close();throw e;}}
    public RoomCode ticket(){return ticket;}public int localPort(){return listener.getLocalPort();}public boolean isClosed(){return closed.get();}public int connections(){return MAX_CONNECTIONS-slots.availablePermits();}
    public boolean isReachable() { return !isClosed() && reachable; }

    /** Reports connection count, reachability and closure on the thread where they change. */
    public void observe(Runnable changed) {
        observe(changed, host ? 15_000 : 30_000, 5_000);
    }

    synchronized void observe(Runnable changed, long idleMs, long retryMs) {
        if (observer != null) throw new IllegalStateException("Room is already observed");
        Objects.requireNonNull(changed);
        healthIdleMs = idleMs;
        healthRetryMs = retryMs;
        scheduleHealth(idleMs);
        observer = changed;
        signal();
    }

    private void signal() {
        Runnable changed = observer;
        if (changed != null) changed.run();
    }

    private void scheduleHealth(long delay) {
        try {
            healthCheck = clock.schedule(() -> checkHealth(false), delay, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException stopped) {
            // A connection can close the room while its next check is being scheduled.
        }
    }

    private void checkHealth(boolean requestedByConnection) {
        if (isClosed()) return;
        if (!requestedByConnection && connections() != 0 && consecutiveFailures == 0) {
            scheduleHealth(healthIdleMs);
            return;
        }
        boolean available = false;
        try (Socket probe = host ? new Socket() : clientSockets.createSocket()) {
            track(probe);
            try {
                if (host) probe.connect(new InetSocketAddress(GAME_HOST, gamePort), 2500);
                else authenticate((SSLSocket) probe, ticket, 2500, 4000);
                available = true;
            } finally {
                untrack(probe);
            }
        } catch (IOException unavailable) {
            // The same listener stays available for retry, with the original local port.
        }
        if (isClosed()) return;
        if (available) {
            consecutiveFailures = 0;
        } else if (consecutiveFailures < 2) {
            consecutiveFailures++;
            // Recheck a newly confirmed outage promptly, even if nobody attempts a join.
            recoveryDelayMs = Math.min(healthIdleMs, healthRetryMs);
        } else {
            // A long-running outage eventually uses the ordinary idle polling interval.
            recoveryDelayMs += Math.min(recoveryDelayMs, healthIdleMs - recoveryDelayMs);
        }
        setReachable(consecutiveFailures < 2);
        scheduleHealth(available ? healthIdleMs : recoveryDelayMs);
    }

    private void setReachable(boolean next) {
        if (reachable == next) return;
        reachable = next;
        signal();
    }

    private void checkAfterConnectionFailure() {
        if (observer == null || isClosed() || consecutiveFailures != 0
                || !pathCheckQueued.compareAndSet(false, true)) return;
        try {
            clock.execute(() -> {
                try {
                    // Preserve the retry interval if a probe already detected a failure.
                    if (!isClosed() && consecutiveFailures == 0) {
                        healthCheck.cancel(false);
                        checkHealth(true);
                    }
                } finally {
                    pathCheckQueued.set(false);
                }
            });
        } catch (RejectedExecutionException stopped) {
            pathCheckQueued.set(false);
        }
    }

    private void recordWorkingConnection() {
        if (observer == null || isClosed() || consecutiveFailures == 0) return;
        try {
            clock.execute(() -> {
                if (isClosed() || consecutiveFailures == 0) return;
                consecutiveFailures = 0;
                setReachable(true);
                healthCheck.cancel(false);
                scheduleHealth(healthIdleMs);
            });
        } catch (RejectedExecutionException stopped) {
            // The room was stopped before publishing recovery.
        }
    }

    private void track(Socket socket) throws IOException {
        synchronized (sockets) {
            if (isClosed()) {
                closeSocket(socket);
                throw new SocketException("Room closed");
            }
            sockets.add(socket);
        }
    }

    private void untrack(Socket socket) {
        synchronized (sockets) {
            sockets.remove(socket);
        }
    }

    private void releaseSlot() {
        slots.release();
        signal();
    }

    private void accept() {
        while (!isClosed()) {
            try {
                Socket incoming = listener.accept();
                if (!slots.tryAcquire()) {
                    closeSocket(incoming);
                    continue;
                }
                try {
                    track(incoming);
                    signal();
                    workers.execute(() -> connect(incoming));
                } catch (RejectedExecutionException | IOException stopped) {
                    untrack(incoming);
                    closeSocket(incoming);
                    releaseSlot();
                }
            } catch (IOException stopped) {
                close();
            }
        }
    }
    private void connect(Socket incoming) {
        Socket other = null;
        boolean transferred = false;
        try {
            incoming.setTcpNoDelay(true);
            incoming.setSoTimeout(HANDSHAKE_MS);
            if (ticket.expires <= System.currentTimeMillis()) throw new IOException("房间码已过期");
            SSLSocket tls;
            if (host) {
                tls = (SSLSocket) incoming;
                offerFrames(tls);
                withHandshakeDeadline(tls, HANDSHAKE_MS, () -> authenticateIncoming(tls));
                other = new Socket();
                track(other);
                openPath(other);
                DataOutputStream out = new DataOutputStream(tls.getOutputStream());
                out.writeInt(OK);
                out.flush();
            } else {
                other = clientSockets.createSocket();
                track(other);
                openPath(other);
                tls = (SSLSocket) other;
            }
            other.setTcpNoDelay(true);
            other.setSoTimeout(0);
            incoming.setSoTimeout(0);
            if (framesNegotiated(tls)) {
                FramedBridge bridge = new FramedBridge(incoming, other, host ? other : incoming, tls);
                workers.execute(bridge::receive);
                transferred = true;
                bridge.send();
                return;
            }
            Socket peer = other;
            AtomicBoolean done = new AtomicBoolean();
            Runnable cleanup = () -> {
                if (done.compareAndSet(false, true)) releaseConnection(incoming, peer);
            };
            workers.execute(() -> pump(peer, incoming, cleanup));
            transferred = true;
            pump(incoming, peer, cleanup);
        } catch (Exception ignored) {
            // No addresses, codes or credentials are logged.
        } finally {
            if (!transferred) releaseConnection(incoming, other);
        }
    }

    private void authenticateIncoming(SSLSocket tls) throws IOException {
        tls.startHandshake();
        DataInputStream in = new DataInputStream(tls.getInputStream());
        if (in.readInt() != MAGIC) throw new IOException("连接协议不正确");
        byte[] secret = new byte[32];
        in.readFully(secret);
        if (!MessageDigest.isEqual(secret, ticket.secret())) throw new IOException("连接密钥不匹配");
    }

    private void openPath(Socket socket) throws IOException {
        try {
            if (host) socket.connect(new InetSocketAddress(GAME_HOST, gamePort), 4000);
            else authenticate((SSLSocket) socket, ticket, 6000, HANDSHAKE_MS, 6000 + HANDSHAKE_MS, true);
        } catch (IOException failure) {
            checkAfterConnectionFailure();
            throw failure;
        }
        recordWorkingConnection();
    }

    private void releaseConnection(Socket incoming, Socket peer) {
        closeSocket(incoming);
        closeSocket(peer);
        untrack(incoming);
        untrack(peer);
        releaseSlot();
    }
    private static void authenticate(SSLSocket remote, RoomCode ticket, int connectMs, int readMs) throws IOException {
        authenticate(remote, ticket, connectMs, readMs, connectMs + readMs);
    }

    static void authenticate(SSLSocket remote, RoomCode ticket, int connectMs, int readMs, int totalMs) throws IOException {
        authenticate(remote, ticket, connectMs, readMs, totalMs, false);
    }

    private static void authenticate(SSLSocket remote, RoomCode ticket, int connectMs, int readMs,
                                     int totalMs, boolean offerFrames) throws IOException {
        if (ticket.expires <= System.currentTimeMillis()) throw new IOException("房间码已过期");
        withHandshakeDeadline(remote, totalMs, () -> {
            remote.setEnabledProtocols(modern(remote.getSupportedProtocols()));
            remote.setEnabledCipherSuites(roomCipherSuites(remote.getSupportedCipherSuites()));
            if (offerFrames) offerFrames(remote);
            remote.setSoTimeout(readMs);
            remote.connect(new InetSocketAddress(ticket.address, ticket.port), connectMs);
            remote.startHandshake();
            DataOutputStream out = new DataOutputStream(remote.getOutputStream());
            out.writeInt(MAGIC);
            out.write(ticket.secret());
            out.flush();
            if (new DataInputStream(remote.getInputStream()).readInt() != OK)
                throw new IOException("房间连接未确认");
        });
    }

    private static Method alpnMethod(Class<?> owner, String name, Class<?>... arguments) {
        try {
            return owner.getMethod(name, arguments);
        } catch (NoSuchMethodException unavailable) {
            return null;
        }
    }

    private static void offerFrames(SSLSocket socket) throws IOException {
        if (SET_APPLICATION_PROTOCOLS == null || GET_APPLICATION_PROTOCOL == null) return;
        try {
            if (socket.getClass().getMethod("getApplicationProtocol").getDeclaringClass() == SSLSocket.class) return;
            SSLParameters parameters = socket.getSSLParameters();
            SET_APPLICATION_PROTOCOLS.invoke(parameters, (Object) new String[]{FRAMED_PROTOCOL});
            socket.setSSLParameters(parameters);
        } catch (UnsupportedOperationException unavailable) {
            // A provider without ALPN uses the original authenticated byte stream.
        } catch (ReflectiveOperationException failure) {
            throw new IOException("无法设置房间传输协议", failure);
        }
    }

    private static boolean framesNegotiated(SSLSocket socket) throws IOException {
        if (GET_APPLICATION_PROTOCOL == null) return false;
        try {
            if (socket.getClass().getMethod("getApplicationProtocol").getDeclaringClass() == SSLSocket.class) return false;
            return FRAMED_PROTOCOL.equals(GET_APPLICATION_PROTOCOL.invoke(socket));
        } catch (ReflectiveOperationException failure) {
            throw new IOException("无法读取房间传输协议", failure);
        }
    }

    private final class FramedBridge {
        private final Socket incoming, peer, local;
        private final SSLSocket tls;
        private boolean finished;
        private ScheduledFuture<?> drainDeadline;

        FramedBridge(Socket incoming, Socket peer, Socket local, SSLSocket tls) {
            this.incoming = incoming;
            this.peer = peer;
            this.local = local;
            this.tls = tls;
        }

        void send() {
            boolean eof = false;
            try {
                byte[] frame = new byte[FRAME_BYTES + 2];
                InputStream input = local.getInputStream();
                OutputStream output = tls.getOutputStream();
                int count;
                while ((count = input.read(frame, 2, FRAME_BYTES)) != -1) {
                    if (count == 0) continue;
                    frame[0] = (byte) (count >>> 8);
                    frame[1] = (byte) count;
                    output.write(frame, 0, count + 2);
                }
                frame[0] = frame[1] = 0;
                output.write(frame, 0, 2);
                output.flush();
                eof = true;
            } catch (IOException interrupted) {
                // A failed transfer closes both directions immediately.
            } finally {
                endDirection(eof);
            }
        }

        void receive() {
            boolean eof = false;
            try {
                byte[] data = new byte[FRAME_BYTES];
                DataInputStream input = new DataInputStream(tls.getInputStream());
                OutputStream output = local.getOutputStream();
                for (int count = input.readUnsignedShort(); count != 0; count = input.readUnsignedShort()) {
                    if (count > data.length) throw new IOException("房间数据分段超出限制");
                    input.readFully(data, 0, count);
                    output.write(data, 0, count);
                }
                local.shutdownOutput();
                eof = true;
            } catch (IOException interrupted) {
                // An incomplete frame is a failed transfer.
            } finally {
                endDirection(eof);
            }
        }

        private void endDirection(boolean eof) {
            synchronized (this) {
                if (finished) return;
                if (eof && drainDeadline == null && !isClosed()) {
                    try {
                        drainDeadline = clock.schedule(this::close, HALF_CLOSE_DRAIN_MS, TimeUnit.MILLISECONDS);
                        return;
                    } catch (RejectedExecutionException stopped) {
                        // Room closure raced with the first EOF.
                    }
                }
            }
            close();
        }

        private void close() {
            synchronized (this) {
                if (finished) return;
                finished = true;
                if (drainDeadline != null) drainDeadline.cancel(false);
            }
            releaseConnection(incoming, peer);
        }
    }

    @FunctionalInterface
    private interface Handshake { void run() throws IOException; }

    /** Limits the entire negotiation independently of the per-read socket timeout. */
    private static void withHandshakeDeadline(Socket socket, int totalMs, Handshake handshake) throws IOException {
        AtomicBoolean finished = new AtomicBoolean();
        ScheduledFuture<?> timeout = HANDSHAKE_DEADLINES.schedule(() -> {
            if (finished.compareAndSet(false, true)) abortSocket(socket);
        }, totalMs, TimeUnit.MILLISECONDS);
        IOException failure = null;
        boolean expired;
        try {
            handshake.run();
        } catch (IOException error) {
            failure = error;
        } finally {
            expired = !finished.compareAndSet(false, true);
            timeout.cancel(false);
        }
        if (expired) {
            SocketTimeoutException error = new SocketTimeoutException("房间握手超时，请检查网络后重试");
            if (failure != null) error.initCause(failure);
            throw error;
        }
        if (failure != null) throw failure;
    }
    public static void verify(RoomCode ticket)throws IOException{verify(ticket,s->{});}
    public static void verify(RoomCode ticket,java.util.function.Consumer<Socket> tracking)throws IOException{
        try(SSLSocket socket=(SSLSocket)pinned(ticket.pin()).getSocketFactory().createSocket()){tracking.accept(socket);authenticate(socket,ticket,6000,HANDSHAKE_MS);}catch(GeneralSecurityException e){throw new IOException("无法初始化房间证书校验",e);}
    }
    private static String[] modern(String[] supported) throws SSLException {
        return supportedOptions(supported, "TLSv1.3", "TLSv1.2");
    }

    private static String[] roomCipherSuites(String[] supported) throws SSLException {
        return supportedOptions(supported,
                "TLS_AES_128_GCM_SHA256", "TLS_AES_256_GCM_SHA384",
                "TLS_CHACHA20_POLY1305_SHA256",
                "TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256",
                "TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256",
                "TLS_ECDHE_ECDSA_WITH_AES_256_GCM_SHA384",
                "TLS_ECDHE_RSA_WITH_AES_256_GCM_SHA384");
    }

    private static String[] supportedOptions(String[] supported, String... allowed) throws SSLException {
        String[] enabled = Arrays.stream(allowed).filter(Arrays.asList(supported)::contains).toArray(String[]::new);
        if (enabled.length == 0) throw new SSLException("设备不支持房间所需的 TLS 配置");
        return enabled;
    }
    private static void pump(Socket from,Socket to,Runnable cleanup){try{byte[] buffer=new byte[16384];InputStream in=from.getInputStream();OutputStream out=to.getOutputStream();int n;while((n=in.read(buffer))>=0){if(n>0)out.write(buffer,0,n);}}catch(IOException ignored){}finally{cleanup.run();}}
    private static void closeSocket(Socket s){if(s!=null){try{s.setSoTimeout(1000);}catch(Exception ignored){}try{s.close();}catch(IOException ignored){}}}
    private static void abortSocket(Socket socket) {
        try { socket.setSoLinger(true, 0); } catch (IOException | UnsupportedOperationException ignored) {}
        closeSocket(socket);
    }
    public static SSLContext pinned(byte[] pin)throws GeneralSecurityException{
        byte[] expectedPin = pin.clone();
        SSLContext tls=SSLContext.getInstance("TLS");tls.init(null,new TrustManager[]{new X509TrustManager(){public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}public void checkClientTrusted(X509Certificate[] c,String a)throws CertificateException{throw new CertificateException("不接受客户端证书");}public void checkServerTrusted(X509Certificate[] chain,String a)throws CertificateException{try{if(chain==null||chain.length==0||!MessageDigest.isEqual(MessageDigest.getInstance("SHA-256").digest(chain[0].getEncoded()),expectedPin))throw new CertificateException("房间证书不匹配");chain[0].checkValidity();}catch(GeneralSecurityException e){throw new CertificateException("房间证书校验失败",e);}}}},new SecureRandom());tls.getClientSessionContext().setSessionCacheSize(16);tls.getClientSessionContext().setSessionTimeout(300);return tls;
    }
    @Override public void close() {
        if (!closed.compareAndSet(false, true)) return;
        try { listener.close(); } catch (IOException ignored) {}
        Socket[] pending;
        synchronized (sockets) {
            pending = sockets.toArray(new Socket[0]);
            sockets.clear();
        }
        workers.shutdownNow();
        clock.shutdownNow();
        if (pending.length > 0) {
            Thread cleanup = new Thread(() -> {
                for (Socket socket : pending) abortSocket(socket);
            }, "maple-room-close");
            cleanup.setDaemon(true);
            cleanup.start();
        }
        signal();
    }
}
