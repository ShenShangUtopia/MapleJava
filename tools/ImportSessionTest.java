import com.maplecraft.ImportSession;
import java.io.*;
import java.nio.file.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

public final class ImportSessionTest {
    static int count;
    static void check(boolean value) { if (!value) throw new AssertionError(); count++; }
    static File file(Path dir) throws IOException { return Files.createTempFile(dir,"ready-",".mrpack").toFile(); }
    public static void main(String[] args) throws Exception {
        Path dir=Files.createTempDirectory("maple-session-");
        ImportSession cancelled=new ImportSession();File a=file(dir);cancelled.stage(a);cancelled.close();cancelled.close();check(!a.exists());check(!cancelled.handOff());
        File late=file(dir);try{cancelled.stage(late);throw new AssertionError();}catch(InterruptedIOException expected){check(!late.exists());}
        ImportSession sent=new ImportSession();File b=file(dir);sent.stage(b);check(sent.handOff());check(!sent.handOff());sent.close();check(b.exists());Files.delete(b.toPath());
        ImportSession closing=new ImportSession();File c=file(dir);
        try(InputStream stream=new ByteArrayInputStream(new byte[0]){@Override public void close()throws IOException{throw new IOException("provider close failed");}}){closing.stage(c);}catch(IOException expected){closing.close();}check(!c.exists());
        ImportSession raced=new ImportSession();File d=file(dir);CountDownLatch release=new CountDownLatch(1);AtomicReference<Throwable> problem=new AtomicReference<>();
        Thread worker=new Thread(()->{try{release.await();raced.stage(d);problem.set(new AssertionError("late preparation accepted"));}catch(InterruptedIOException expected){}catch(Throwable e){problem.set(e);}});worker.start();raced.close();release.countDown();worker.join(3000);check(!worker.isAlive());check(problem.get()==null);check(!d.exists());
        AtomicReference<Throwable> races=new AtomicReference<>();
        for(int round=0;round<50;round++) {
            ImportSession session=new ImportSession();File prepared=file(dir);CountDownLatch start=new CountDownLatch(1);
            Thread producer=new Thread(()->{try{start.await();session.stage(prepared);}catch(InterruptedIOException expected){}catch(Throwable error){races.set(error);}});
            Thread closer=new Thread(()->{try{start.await();session.close();}catch(Throwable error){races.set(error);}});
            producer.start();closer.start();start.countDown();producer.join(3000);closer.join(3000);
            if(producer.isAlive()||closer.isAlive()||prepared.exists())races.set(new AssertionError("concurrent import cleanup failed"));
        }
        check(races.get()==null);
        try(java.util.stream.Stream<Path> files=Files.list(dir)){check(files.count()==0);}Files.delete(dir);
        System.out.println("PASS "+count+" import lifecycle checks plus 50 concurrent completion/cancellation rounds: late completion, successful handoff and provider-close failure");
    }
}
