package br.app.wifilivresp;

import java.net.Inet4Address;
import java.net.InetAddress;

final class AutoLink {
    private AutoLink(){}
    static boolean localPeer(InetAddress local, InetAddress peer, int prefix){
        if(!(local instanceof Inet4Address)||!(peer instanceof Inet4Address)||prefix<16||prefix>30
                || !peer.isSiteLocalAddress() || local.equals(peer))return false;
        byte[] a=local.getAddress(),b=peer.getAddress();
        for(int i=0;i<prefix;i++)if(((a[i/8]^b[i/8])&(128>>(i%8)))!=0)return false;
        return true;
    }
    // AOSP's conventional owner address is used only when Android hides the
    // interface prefix, the system confirms group ownership, and the uplink
    // does not overlap that subnet. Never guess an arbitrary subnet.
    static int groupPrefix(int observed, InetAddress local, boolean conflictingUplink){
        if(observed>=16&&observed<=30)return observed;
        if(observed!=-1||conflictingUplink||!(local instanceof Inet4Address))return -1;
        byte[] ip=local.getAddress();
        return (ip[0]&255)==192&&(ip[1]&255)==168&&(ip[2]&255)==49&&(ip[3]&255)==1?24:-1;
    }
    static boolean matches(String pinned,String proposed){
        return proposed!=null&&!proposed.isEmpty()&&pinned!=null&&(pinned.isEmpty()||pinned.equals(proposed));
    }
    static int retry(int misses){return misses<3?2000:misses<6?8000:60000;}
}
