import com.maplecraft.*;
import java.lang.management.ManagementFactory;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import javax.net.ssl.*;

/** Desktop JVM allocation/queue models. Does not measure Minecraft FPS or Android RAM. */
public final class PerformanceCheck {
    static final BiConsumer<Integer,Boolean> OUTPUT=(key,down)->{};
    static final com.sun.management.ThreadMXBean MEMORY=(com.sun.management.ThreadMXBean)ManagementFactory.getThreadMXBean();
    static final String ID=UUID.randomUUID().toString();
    static long allocated(){return MEMORY.getThreadAllocatedBytes(Thread.currentThread().getId());}
    static long bytes(Runnable work){long start=allocated();work.run();return allocated()-start;}
    static void movement(boolean cached,int count){
        TouchKeyOwners keys=new TouchKeyOwners();String up="direction:"+ID+":up",down="direction:"+ID+":down",left="direction:"+ID+":left",right="direction:"+ID+":right";
        for(int n=0;n<count;n++){
            keys.set(cached?up:"direction:"+ID+":up",17,true,OUTPUT);
            keys.set(cached?down:"direction:"+ID+":down",31,false,OUTPUT);
            keys.set(cached?left:"direction:"+ID+":left",30,false,OUTPUT);
            keys.set(cached?right:"direction:"+ID+":right",32,false,OUTPUT);
        }
        if(keys.heldCount()!=1)throw new AssertionError();keys.releaseAll(OUTPUT);
    }
    static int queueSize(Object tasks)throws Exception{
        Field field=tasks.getClass().getDeclaredField("clock");field.setAccessible(true);Object executor=field.get(tasks);
        while(!(executor instanceof ScheduledThreadPoolExecutor)){
            Field delegate=null;
            for(Class<?> type=executor.getClass();type!=null&&delegate==null;type=type.getSuperclass())
                for(Field f:type.getDeclaredFields())if(ExecutorService.class.isAssignableFrom(f.getType())){delegate=f;break;}
            if(delegate==null)throw new AssertionError("scheduler delegate not found");delegate.setAccessible(true);executor=delegate.get(executor);
        }
        return ((ScheduledThreadPoolExecutor)executor).getQueue().size();
    }
    static int cancelledQueue(boolean before,int count)throws Exception{
        if(before){try(com.maplecraft.before.PageTasks tasks=new com.maplecraft.before.PageTasks(Runnable::run)){
            for(int n=0;n<count;n++){tasks.start(t->{Thread.sleep(10000);return null;},600000,(v,e)->{});tasks.cancel();}return queueSize(tasks);
        }}else{try(PageTasks tasks=new PageTasks(Runnable::run)){
            for(int n=0;n<count;n++){tasks.start(t->{Thread.sleep(10000);return null;},600000,(v,e)->{});tasks.cancel();}return queueSize(tasks);
        }}
    }
    static void sockets(boolean cached,int count,SSLSocketFactory factory,byte[] pin){
        try{for(int n=0;n<count;n++){
            SSLSocketFactory selected=cached?factory:com.maplecraft.before.DirectRoom.pinned(pin).getSocketFactory();
            try(SSLSocket socket=(SSLSocket)selected.createSocket()){if(!socket.getUseClientMode())throw new AssertionError();}
        }}catch(Exception e){throw new RuntimeException(e);}
    }
    public static void main(String[] args)throws Exception{
        if(!MEMORY.isThreadAllocatedMemorySupported())throw new IllegalStateException("allocation counters unavailable");
        MEMORY.setThreadAllocatedMemoryEnabled(true);
        for(int n=0;n<4;n++){movement(false,20000);movement(true,20000);}
        int moves=250000;long oldMoves=bytes(()->movement(false,moves)),newMoves=bytes(()->movement(true,moves));
        int oldQueue=cancelledQueue(true,1000),newQueue=cancelledQueue(false,1000);
        byte[] pin=new byte[32];new java.security.SecureRandom().nextBytes(pin);SSLContext context=DirectRoom.pinned(pin);SSLSocketFactory factory=context.getSocketFactory();
        sockets(false,20,factory,pin);sockets(true,20,factory,pin);
        long oldSockets=bytes(()->sockets(false,100,factory,pin)),newSockets=bytes(()->sockets(true,100,factory,pin));
        if(newQueue!=0||oldQueue!=1000)throw new AssertionError("cancelled deadline queue: "+oldQueue+" -> "+newQueue);
        if(context.getClientSessionContext().getSessionCacheSize()>16||context.getClientSessionContext().getSessionCacheSize()<=0)throw new AssertionError("unbounded TLS sessions");
        System.out.println("{\"scope\":\"Windows JDK21 desktop allocation/queue models; not Android memory, power or FPS\",\"movement_iterations\":"+moves+",\"movement_old_bytes\":"+oldMoves+",\"movement_cached_bytes\":"+newMoves+",\"cancelled_deadlines_before\":"+oldQueue+",\"cancelled_deadlines_after\":"+newQueue+",\"unconnected_tls_sockets\":100,\"tls_fresh_context_bytes\":"+oldSockets+",\"tls_reused_context_bytes\":"+newSockets+",\"tls_session_limit\":"+context.getClientSessionContext().getSessionCacheSize()+",\"tls_session_timeout_seconds\":"+context.getClientSessionContext().getSessionTimeout()+"}");
    }
}
