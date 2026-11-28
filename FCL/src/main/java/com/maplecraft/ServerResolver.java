package com.maplecraft;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.IntUnaryOperator;
import java.util.logging.Logger;

/** Bounded DNS work, injectable without Android for deterministic SRV/AAAA/timeout tests. */
public final class ServerResolver {
    public interface Dns {
        List<Srv> srv(String serviceName) throws IOException;
        InetAddress[] addresses(String host) throws IOException;
    }
    public static final class Srv {
        public final int priority, weight, port;
        public final String target;
        public Srv(int priority, int weight, int port, String target) {
            this.priority=priority; this.weight=weight; this.port=port; this.target=target;
        }
    }
    public static final class Targets {
        public final List<ServerAddress> entries;
        public final boolean srv;
        public final String outcome;
        Targets(List<ServerAddress> entries, boolean srv, String outcome) {
            this.entries=Collections.unmodifiableList(entries); this.srv=srv; this.outcome=outcome;
        }
    }
    private static final Logger LOG=Logger.getLogger(ServerResolver.class.getName());
    private static ThreadPoolExecutor workers(String name) {
        ThreadPoolExecutor pool=new ThreadPoolExecutor(2,2,30,TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(8),r->{Thread t=new Thread(r,name);t.setDaemon(true);return t;},new ThreadPoolExecutor.AbortPolicy());
        pool.allowCoreThreadTimeOut(true);return pool;
    }
    // Legacy getAllByName may ignore interruption: it must never occupy an SRV worker.
    private static final ThreadPoolExecutor SRV_WORKERS=workers("maple-srv"), ADDRESS_WORKERS=workers("maple-address");
    private static volatile Dns platform=new Dns() {
        public List<Srv> srv(String name) { return Collections.emptyList(); }
        public InetAddress[] addresses(String host)throws IOException{return InetAddress.getAllByName(host);}
    };
    private final Dns dns;
    private final IntUnaryOperator random;
    private final int srvTimeout, addressTimeout;
    private final ThreadPoolExecutor srvWorkers, addressWorkers;
    public ServerResolver(Dns dns) { this(dns, bound->ThreadLocalRandom.current().nextInt(bound),1800,2500); }
    public ServerResolver(Dns dns, IntUnaryOperator random, int srvTimeout, int addressTimeout) {
        this(dns,random,srvTimeout,addressTimeout,SRV_WORKERS,ADDRESS_WORKERS);
    }
    ServerResolver(Dns dns, IntUnaryOperator random, int srvTimeout, int addressTimeout,
                   ThreadPoolExecutor srvWorkers, ThreadPoolExecutor addressWorkers) {
        this.dns=dns;this.random=random;this.srvTimeout=srvTimeout;this.addressTimeout=addressTimeout;
        this.srvWorkers=srvWorkers;this.addressWorkers=addressWorkers;
    }
    public static void install(Dns dns) { platform=Objects.requireNonNull(dns); }
    public static ServerResolver system() { return new ServerResolver(platform); }

    public String launchAddress(String input)throws IOException {
        if(input==null||input.isBlank())return input;
        ServerAddress original=ServerAddress.parse(input);
        Targets result=targets(original,null);
        if(original.usesSrv()) {
            String message="Launch DNS "+original.host+": "+result.outcome+" -> "+result.entries.get(0);
            if(result.srv)LOG.info(message);else LOG.warning(message);
        }
        return result.entries.get(0).toString();
    }

    public Targets targets(ServerAddress original, PageTasks.Ticket ticket)throws IOException {
        check(ticket);
        if(!original.usesSrv())return new Targets(new ArrayList<>(List.of(original)),false,"explicit-or-literal");
        String host=original.host.endsWith(".")?original.host.substring(0,original.host.length()-1):original.host;
        List<Srv> records;
        try { records=bounded(srvWorkers,()->dns.srv("_minecraft._tcp."+host),srvTimeout,ticket); }
        catch(InterruptedIOException stop){if(stop instanceof SocketTimeoutException)return fallback(original,"SRV timeout");throw stop;}
        catch(IOException failed){return fallback(original,"SRV unavailable");}
        if(records==null || records.isEmpty())return fallback(original,"no SRV");
        if(records.size()==1 && records.get(0)!=null && ".".equals(records.get(0).target))throw new UnknownHostException("此域名的 SRV 记录声明游戏服务不可用");
        if(records.size()>32)LOG.warning("SRV limits for "+host+": received="+records.size()+", inspected<=128, selected<=32");
        List<Srv> ordered=order(records,random);
        List<ServerAddress> result=new ArrayList<>();boolean ipTarget=false;
        for(Srv r:ordered) {
            try {
                if(r.target==null || r.target.equals("."))continue;
                String target=r.target.endsWith(".")?r.target.substring(0,r.target.length()-1):r.target;
                ServerAddress address=ServerAddress.parse((target.contains(":")?"["+target+"]":target)+":"+r.port);
                if(address.isNumeric()) {
                    ipTarget=true;LOG.warning("Ignored invalid SRV IP target for "+host+": "+r.target);
                }else result.add(address);
            } catch(IllegalArgumentException invalid){/* malformed answer is not a destination */}
        }
        return result.isEmpty()?fallback(original,ipTarget?"no usable SRV (ip target)":"no usable SRV"):new Targets(result,true,"SRV");
    }

    private Targets fallback(ServerAddress original,String outcome){return new Targets(new ArrayList<>(List.of(original)),false,outcome);}

    public InetAddress[] addresses(String host,PageTasks.Ticket ticket)throws IOException {
        check(ticket);
        if(host.contains(":") || host.matches("[0-9.]+"))return new InetAddress[]{InetAddress.getByName(host)};
        InetAddress[] result;
        try { result=bounded(addressWorkers,()->dns.addresses(host),addressTimeout,ticket); }
        catch(SocketTimeoutException timeout){LOG.warning("A/AAAA query timed out: "+host);throw timeout;}
        if(result==null || result.length==0)throw new UnknownHostException(host);
        return result;
    }

    /** Lowest priority first; RFC 2782 inclusive weighted draws, with zero weights first. */
    static List<Srv> order(List<Srv> records,IntUnaryOperator random) {
        TreeMap<Integer,List<Srv>> groups=new TreeMap<>();
        for(Srv r:records.subList(0,Math.min(128,records.size())))if(r!=null && r.priority>=0 && r.priority<=65535 && r.weight>=0 && r.weight<=65535 && r.port>0 && r.port<=65535)
            groups.computeIfAbsent(r.priority,k->new ArrayList<>()).add(r);
        List<Srv> result=new ArrayList<>();
        for(List<Srv> remaining:groups.values())while(!remaining.isEmpty()) {
            if(result.size()>=32)return result;
            int sum=remaining.stream().mapToInt(r->r.weight).sum();
            if(sum==0){result.add(remaining.remove(random.applyAsInt(remaining.size())));continue;}
            remaining.sort(Comparator.comparingInt(r->r.weight==0?0:1));
            int draw=random.applyAsInt(sum+1), cumulative=0,index=0;
            for(;index<remaining.size()-1;index++){cumulative+=remaining.get(index).weight;if(cumulative>=draw)break;}
            result.add(remaining.remove(index));
        }
        return result;
    }

    private <T>T bounded(ThreadPoolExecutor workers,Callable<T> query,int timeout,PageTasks.Ticket ticket)throws IOException {
        Future<T> future;
        try{future=workers.submit(query);}catch(RejectedExecutionException busy){throw new IOException("DNS 查询繁忙，请稍后重试",busy);}
        try {
            if(ticket!=null)ticket.track(()->future.cancel(true));
            return future.get(timeout,TimeUnit.MILLISECONDS);
        } catch(TimeoutException timeoutError){future.cancel(true);throw new SocketTimeoutException("DNS 查询超时");}
        catch(InterruptedException cancelled){future.cancel(true);Thread.currentThread().interrupt();throw new InterruptedIOException("操作已取消");}
        catch(CancellationException cancelled){throw new InterruptedIOException("操作已取消");}
        catch(ExecutionException failed){Throwable cause=failed.getCause();if(cause instanceof IOException)throw (IOException)cause;throw new IOException("DNS 查询失败",cause);}
        finally { if(!future.isDone())future.cancel(true); workers.purge(); }
    }
    static void check(PageTasks.Ticket ticket)throws InterruptedIOException {
        try{if(ticket!=null)ticket.check();else if(Thread.currentThread().isInterrupted())throw new InterruptedException();}
        catch(InterruptedException cancelled){throw new InterruptedIOException("操作已取消");}
    }
}
