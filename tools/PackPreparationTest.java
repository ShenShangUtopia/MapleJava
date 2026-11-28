import com.maplecraft.PackPreparation;
import java.io.*;
import java.nio.file.*;
import java.util.concurrent.atomic.*;
import java.util.zip.*;
public class PackPreparationTest {
 static int count;
 static void check(boolean value,String message){if(!value)throw new AssertionError(message);count++;}
 static byte[] zip(boolean index)throws IOException{ByteArrayOutputStream data=new ByteArrayOutputStream();try(ZipOutputStream out=new ZipOutputStream(data)){out.putNextEntry(new ZipEntry(index?"modrinth.index.json":"manifest.json"));out.write("{}".getBytes("UTF-8"));out.closeEntry();}return data.toByteArray();}
 static void empty(File dir){check(dir.list()==null||dir.list().length==0,"no abandoned temporary file");}
 public static void main(String[] args)throws Exception{
  File dir=Files.createTempDirectory("pack-prepare-test").toFile();byte[] data=zip(true);AtomicLong progress=new AtomicLong();
  File ready=PackPreparation.prepare(new ByteArrayInputStream(data),dir,"photo.mrpack",-1,PackPreparation.RESERVE+1048576,()->false,progress::set);
  check(ready.isFile()&&ready.getName().endsWith(".mrpack"),"complete file published");check(progress.get()==data.length,"actual bytes counted");try(ZipFile z=new ZipFile(ready)){check(z.getEntry("modrinth.index.json")!=null,"ZIP readable");}ready.delete();empty(dir);
  try{PackPreparation.prepare(new ByteArrayInputStream("bad".getBytes()),dir,"pack.zip",3,PackPreparation.RESERVE+1024,()->false,n->{});throw new AssertionError();}catch(PackPreparation.Problem e){check(e.getMessage().contains("ZIP"),"invalid ZIP identified");}empty(dir);
  try{PackPreparation.prepare(new ByteArrayInputStream(zip(false)),dir,"pack.mrpack",-1,PackPreparation.RESERVE+1024,()->false,n->{});throw new AssertionError();}catch(PackPreparation.Problem e){check(e.getMessage().contains("modrinth.index"),"missing manifest identified");}empty(dir);
  AtomicBoolean cancelled=new AtomicBoolean();try{PackPreparation.prepare(new ByteArrayInputStream(data),dir,"pack.zip",-1,PackPreparation.RESERVE+1024,cancelled::get,n->cancelled.set(true));throw new AssertionError();}catch(InterruptedIOException expected){check(true,"cancelled");}empty(dir);
  try{PackPreparation.prepare(new ByteArrayInputStream(data),dir,"pack.zip",data.length,PackPreparation.RESERVE+1,()->false,n->{});throw new AssertionError();}catch(PackPreparation.Problem e){check(e.getMessage().contains("空间"),"known size rejected before copy");}empty(dir);
  try{PackPreparation.prepare(new ByteArrayInputStream(data),dir,"pack.zip",-1,PackPreparation.RESERVE+1,()->false,n->{});throw new AssertionError();}catch(PackPreparation.Problem e){check(e.getMessage().contains("空间"),"unknown size budget enforced");}empty(dir);dir.delete();
  System.out.println("PASS "+count+" assertions: verified copy, byte progress, invalid ZIP/manifest, cancellation cleanup, known/unknown size budgets");
 }
}
