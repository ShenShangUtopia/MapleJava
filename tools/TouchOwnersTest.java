import com.maplecraft.TouchKeyOwners;
import java.util.*;
public class TouchOwnersTest {
 public static void main(String[] args){
  TouchKeyOwners keys=new TouchKeyOwners();List<String> out=new ArrayList<>();java.util.function.BiConsumer<Integer,Boolean> sink=(k,d)->out.add(k+":"+d);
  keys.set("stick-up",17,true,sink);for(int n=0;n<200;n++)keys.set("stick-up",17,true,sink);
  keys.set("button",17,true,sink);keys.set("stick-up",17,false,sink);
  if(!out.equals(Arrays.asList("17:true"))||keys.heldCount()!=1)throw new AssertionError(out);
  keys.set("unrelated",17,false,sink);keys.set("button",17,false,sink);
  if(!out.equals(Arrays.asList("17:true","17:false")))throw new AssertionError(out);
  keys.set("a",42,true,sink);keys.set("b",42,true,sink);keys.set("c",57,true,sink);keys.releaseAll(sink);keys.releaseAll(sink);
  if(keys.heldCount()!=0||!out.subList(2,out.size()).equals(Arrays.asList("42:true","57:true","42:false","57:false")))throw new AssertionError(out);
  System.out.println("PASS shared keys, repeated direction states, unrelated releases and pause reset");
 }
}
