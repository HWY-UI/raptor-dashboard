package local.menglong.transfer;

import android.content.Context;
import android.net.*;
import java.net.*;
import java.util.*;

/** Resolve only local LAN interfaces. Never listen on a wildcard, VPN or cellular address. */
final class LanAddresses {
    private LanAddresses(){}
    static boolean lanInterface(String name){
        if(name==null)return false;
        String n=name.toLowerCase(Locale.ROOT);
        return n.startsWith("wlan")||n.startsWith("wifi")||n.startsWith("softap")||n.matches("ap[0-9]+")||
            n.startsWith("eth")||n.startsWith("rndis")||n.startsWith("swlan")||n.startsWith("bridge")||n.startsWith("br-");
    }
    static List<InetAddress> list(Context c){
        LinkedHashSet<InetAddress> result=new LinkedHashSet<>();
        HashSet<InetAddress> blocked=new HashSet<>();
        ConnectivityManager cm=c.getSystemService(ConnectivityManager.class);
        try{
            if(cm!=null)for(Network n:cm.getAllNetworks()){
                NetworkCapabilities caps=cm.getNetworkCapabilities(n);LinkProperties info=cm.getLinkProperties(n);
                if(caps==null||info==null)continue;
                boolean skip=caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)||caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR);
                boolean lan=caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)||caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET);
                for(LinkAddress link:info.getLinkAddresses()){
                    InetAddress addr=link.getAddress();
                    if(skip)blocked.add(addr);else if(lan&&Inbox.privateIp(addr))result.add(addr);
                }
            }
        }catch(RuntimeException issue){IssueLog.add(c,"局域网","系统网络","获取连接类型失败，将检查本机网卡",issue);}
        // Android can expose the tethering interface without a corresponding INTERNET-capable Network.
        try{
            Enumeration<NetworkInterface> all=NetworkInterface.getNetworkInterfaces();
            while(all!=null&&all.hasMoreElements()){
                NetworkInterface net=all.nextElement();
                if(!lanInterface(net.getName())||net.isLoopback()||!net.isUp())continue;
                Enumeration<InetAddress> ips=net.getInetAddresses();
                while(ips.hasMoreElements()){
                    InetAddress a=ips.nextElement();if(Inbox.privateIp(a))result.add(a);
                }
            }
        }catch(SocketException|RuntimeException issue){IssueLog.add(c,"局域网","本机网卡","系统未提供本机网卡信息",issue);}
        result.removeAll(blocked);
        return new ArrayList<>(result);
    }
}
