package com.maplecraft;

import android.content.Context;
import android.net.*;
import android.os.Build;
import android.os.CancellationSignal;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

/** Use Android's active-network resolver, including Private DNS on API 29+. No external DNS service. */
public final class AndroidServerDns implements ServerResolver.Dns {
    private final ConnectivityManager connectivity;
    public AndroidServerDns(Context context){connectivity=context.getApplicationContext().getSystemService(ConnectivityManager.class);}
    @Override public List<ServerResolver.Srv> srv(String name)throws IOException {
        Network network=connectivity.getActiveNetwork();
        if(Build.VERSION.SDK_INT>=29)return Modern.query(network,name);
        return legacy(network,name);
    }
    @Override public InetAddress[] addresses(String host)throws IOException {
        Network network=connectivity.getActiveNetwork();
        if(Build.VERSION.SDK_INT>=29)return Modern.addresses(network,host);
        return network==null?InetAddress.getAllByName(host):network.getAllByName(host);
    }
    private static final class Modern {
        static List<ServerResolver.Srv> query(Network network,String name)throws IOException {
            CancellationSignal cancel=new CancellationSignal();
            byte[] packet=DnsQuery.<byte[]>run(answer -> {
                DnsResolver.getInstance().rawQuery(network,name,1,33,0,Runnable::run,cancel,new DnsResolver.Callback<byte[]>(){
                    @Override public void onAnswer(byte[] bytes,int rcode){answer.complete(bytes);}
                    @Override public void onError(DnsResolver.DnsException error){answer.completeExceptionally(error);}
                });
            },cancel::cancel,1600);
            return DnsSrvPacket.answers(packet,name,-1);
        }
        static InetAddress[] addresses(Network network,String name)throws IOException {
            CancellationSignal cancel=new CancellationSignal();
            List<InetAddress> result=DnsQuery.<List<InetAddress>>run(answer ->
                DnsResolver.getInstance().query(network,name,0,Runnable::run,cancel,new DnsResolver.Callback<List<InetAddress>>() {
                    @Override public void onAnswer(List<InetAddress> addresses,int rcode){
                        if(rcode==0&&!addresses.isEmpty())answer.complete(addresses);
                        else answer.completeExceptionally(new UnknownHostException(name+" (rcode="+rcode+")"));
                    }
                    @Override public void onError(DnsResolver.DnsException error){answer.completeExceptionally(error);}
                }),cancel::cancel,2200);
            return result.toArray(new InetAddress[0]);
        }
    }
    /** API 26-28 have no rawQuery API: ask configured network DNS, with TCP on truncation. */
    private List<ServerResolver.Srv> legacy(Network network,String name)throws IOException {
        LinkProperties links=network==null?null:connectivity.getLinkProperties(network);
        if(links==null||links.getDnsServers().isEmpty())throw new UnknownHostException("没有可用的系统 DNS");
        List<InetSocketAddress> servers=new ArrayList<>();for(InetAddress server:links.getDnsServers())servers.add(new InetSocketAddress(server,53));
        return LegacyDns.query(name,servers,new LegacyDns.Binder(){
            public void bind(DatagramSocket socket)throws IOException{if(network!=null)network.bindSocket(socket);}
            public void bind(Socket socket)throws IOException{if(network!=null)network.bindSocket(socket);}
        },1500);
    }
}
