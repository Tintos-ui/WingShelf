package de.wingshelf.neutralcheck;
import java.net.*;
import android.net.ConnectivityManager;
/** Only compiled by this non-launchable instrumentation target. No interface selection or LAN destination. */
final class PrivateWifi {
    final PrivateWifi network=this;
    final InetAddress local=InetAddress.getByAddress(new byte[]{127,0,0,1}), peer=local;
    PrivateWifi() throws Exception { recheck(null); }
    static PrivateWifi checkSelection(ConnectivityManager cm,String pc)throws Exception{if(!"127.0.0.1".equals(pc))throw new SecurityException();return new PrivateWifi();}
    void bindSocket(Socket raw)throws Exception{ recheck(null); if(raw.isConnected()||raw.isBound())throw new SecurityException(); }
    void recheck(ConnectivityManager ignored){
        if(!local.isLoopbackAddress()||peer!=local||!"de.wingshelf.emulatortls".equals(
            android.app.Application.getProcessName()))throw new SecurityException();
    }
}
