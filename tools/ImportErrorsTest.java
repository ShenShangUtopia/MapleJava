import com.maplecraft.*;import java.io.*;import java.nio.file.*;import java.util.*;import java.util.zip.*;
public class ImportErrorsTest {
 public static void main(String[] args)throws Exception{
  ByteArrayOutputStream bytes=new ByteArrayOutputStream();try(ZipOutputStream zip=new ZipOutputStream(bytes)){zip.putNextEntry(new ZipEntry("modrinth.index.json"));zip.write("{}".getBytes("UTF-8"));zip.closeEntry();}byte[] data=bytes.toByteArray();
  Path dir=Files.createTempDirectory("maple-import-check");int checks=0;
  for(long size:new long[]{data.length-1,data.length+1}){
   try{PackPreparation.prepare(new ByteArrayInputStream(data),dir.toFile(),"sample.mrpack",size,PackPreparation.RESERVE+1048576,()->false,n->{});throw new AssertionError("size mismatch accepted");}catch(PackPreparation.Problem expected){if(!expected.getMessage().contains("文件"))throw new AssertionError(expected);checks++;}
   try(java.util.stream.Stream<Path> files=Files.list(dir)){if(files.count()!=0)throw new AssertionError("partial file remains");checks++;}
  }
  File ready=PackPreparation.prepare(new ByteArrayInputStream(data),dir.toFile(),"sample.mrpack",data.length,PackPreparation.RESERVE+1048576,()->false,n->{});if(!ready.isFile())throw new AssertionError();ready.delete();Files.delete(dir);checks++;
  Throwable[] failures={new IOException("secret",new java.net.UnknownHostException("https://private/?token=secret")),new java.net.SocketTimeoutException("secret"),new javax.net.ssl.SSLHandshakeException("secret"),new SecurityException("secret"),new IOException("secret",new ZipException("secret"))};
  for(Throwable failure:failures){String text=UiErrors.message(failure);if(text.contains("secret")||text.contains("https://")||text.isEmpty())throw new AssertionError(text);checks++;}
  String restriction="离线局域网入口仅接受本机或私有网络地址；公网地址请使用普通服务器入口";if(!UiErrors.message(new IllegalArgumentException(restriction)).equals(restriction))throw new AssertionError();checks++;
  Exception a=new Exception("secret"),b=new Exception("secret");a.initCause(b);b.initCause(a);if(UiErrors.message(a).contains("secret"))throw new AssertionError();checks++;
  System.out.println("PASS "+checks+" import-size, cleanup and safe-error assertions");
 }
}
