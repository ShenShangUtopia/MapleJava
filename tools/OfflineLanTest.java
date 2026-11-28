import com.maplecraft.*;
import java.net.*;
public class OfflineLanTest {
 static int passed=0;
 static void check(boolean b){if(!b)throw new AssertionError("case "+passed);passed++;}
 public static void main(String[] args)throws Exception {
 check(OfflineIdentity.uuid("Notch").toString().equals("b50ad385-829d-3141-a216-7e7d7539ba7f"));
 check(OfflineIdentity.uuid("MaplePlayer").equals(OfflineIdentity.uuid("MaplePlayer")));
 check(!OfflineIdentity.uuid("MaplePlayer").equals(OfflineIdentity.uuid("mapleplayer")));
 for(String n:new String[]{"中文","ab","a b","abcdefghijklmnopq","a/b"})try{OfflineIdentity.name(n);throw new AssertionError(n);}catch(IllegalArgumentException e){passed++;}
 for(String n:new String[]{"127.0.0.1","192.168.1.2","10.0.0.1","172.16.0.1","::1","fd00::1"})check(OfflineIdentity.privateAddress(InetAddress.getByName(n)));
 for(String n:new String[]{"8.8.8.8","172.32.0.1","2001:4860:4860::8888"})check(!OfflineIdentity.privateAddress(InetAddress.getByName(n)));
 check(LanRoom.parse("[MOTD]测试[/MOTD][AD]25565[/AD]",InetAddress.getByName("192.168.1.2")).address.port==25565);
 check(LanRoom.parse("[MOTD]x[/MOTD][AD]99999[/AD]",InetAddress.getByName("192.168.1.2"))==null);
 check(LanRoom.parse("[MOTD]x[/MOTD][AD]25565[/AD]",InetAddress.getByName("8.8.8.8"))==null);
 try{OfflineIdentity.localEndpoint("8.8.8.8:25565");throw new AssertionError();}catch(IllegalArgumentException e){passed++;}
 System.out.println("PASS "+passed+" offline identity and LAN parser assertions");
 }
}
