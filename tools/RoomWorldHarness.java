package com.maplecraft;
import javax.net.ssl.*;import java.net.*;import java.io.*;import java.security.*;
/** Test-only bridge around a local Minecraft protocol world fixture. */
public class RoomWorldHarness {
 public static void main(String[] args)throws Exception{
  KeyStore store=KeyStore.getInstance("PKCS12");try(InputStream in=new FileInputStream(args[0])){store.load(in,"test-only-pass".toCharArray());}KeyManagerFactory km=KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());km.init(store,"test-only-pass".toCharArray());SSLContext tls=SSLContext.getInstance("TLS");tls.init(km.getKeyManagers(),null,new SecureRandom());byte[] pin=MessageDigest.getInstance("SHA-256").digest(store.getCertificate("room-test").getEncoded());
  try(DirectRoom host=DirectRoom.host(tls,InetAddress.getByAddress(new byte[]{127,0,0,1}),0,Integer.parseInt(args[1]),"1.12.2",pin);DirectRoom guest=DirectRoom.guest(RoomCode.decode(host.ticket().encode()),0)){
   System.out.println("LOCAL_PORT="+guest.localPort());System.out.flush();new BufferedReader(new InputStreamReader(System.in)).readLine();
  }
 }
}
