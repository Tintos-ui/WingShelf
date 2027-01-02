package de.wingshelf.neutralcheck;

import android.net.ConnectivityManager;
import android.os.SystemClock;
import android.security.keystore.*;
import java.io.*;
import java.net.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.security.spec.ECGenParameterSpec;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import javax.net.ssl.*;
import org.json.*;
import static de.wingshelf.neutralcheck.NeutralApproval.check;
import static java.nio.charset.StandardCharsets.*;

final class Session implements Closeable {
    private static final String PREFIX="ws-lab-only-";
    private final String alias=PREFIX+UUID.randomUUID();
    private final ConnectivityManager cm;
    final PrivateWifi net;
    final Set<Socket> sockets=ConcurrentHashMap.newKeySet();
    volatile boolean closed,stopping;
    volatile long until;
    volatile PairTicket ticket;
    volatile StagePlan grants;
    private volatile long hardLimit=Long.MAX_VALUE;
    private KeyManager[] keys;
    private volatile String phase="A00 · Vorbereitung";
    String diagnostic(Exception e){
        String reason=e instanceof SocketTimeoutException?"Zeitlimit":
            e instanceof SSLHandshakeException?"TLS-Aushandlung":
            e instanceof SSLException?"TLS":
            e instanceof ConnectException?"Verbindung abgelehnt oder unerreichbar":
            e instanceof EOFException?"Gegenstelle geschlossen":
            e instanceof IOException?"Ein-/Ausgabe":
            e instanceof GeneralSecurityException?"Zertifikat oder Schlüssel":"Prüfung fehlgeschlagen";
        PairTicket t=ticket;
        return phase+" · "+(t!=null&&t.trustFailure!=null?t.trustFailure:reason);
    }
    static KeyStore store()throws Exception{
        KeyStore k=KeyStore.getInstance("AndroidKeyStore");k.load(null);return k;
    }
    static synchronized void purge()throws Exception{
        KeyStore k=store();
        for(String a:Collections.list(k.aliases()))if(a.startsWith(PREFIX))k.deleteEntry(a);
    }
    Session(ConnectivityManager cm,PrivateWifi net){
        this.net=net;this.cm=cm;until=now()+120000;
    }
    static long now(){return SystemClock.elapsedRealtime();}
    synchronized void prepare(String code)throws Exception{
        check(!closed);
        phase="A01 · Geräteschlüssel";
        KeyPairGenerator gen=KeyPairGenerator.getInstance("EC","AndroidKeyStore");
        Date expires=new Date(System.currentTimeMillis()+4800000L);
        gen.initialize(new KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_SIGN)
            .setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1"))
            // Conscrypt passes the TLS 1.3 CertificateVerify digest to NONEwithECDSA.
            // Only this single-use, non-exportable P-256 signing key is available to the TLS key manager.
            .setDigests(KeyProperties.DIGEST_SHA256,KeyProperties.DIGEST_NONE).setCertificateNotAfter(expires)
            .setKeyValidityForOriginationEnd(expires)
            .build());
        KeyPair pair=gen.generateKeyPair();
        check(pair.getPrivate().getEncoded()==null);
        X509Certificate cert=(X509Certificate)store().getCertificate(alias);
        phase="A02 · Telefonzertifikat und Einladung";
        ticket=new PairTicket(code,cert,Session::now);
        keys=new KeyManager[]{new X509ExtendedKeyManager(){
            private boolean ec(String type){return "EC".equals(type);}
            public String chooseClientAlias(String[] types,Principal[] names,Socket s){
                if(types!=null)for(String type:types)if(ec(type))return alias;
                return null;
            }
            public String chooseEngineClientAlias(String[] types,Principal[] names,SSLEngine e){
                return chooseClientAlias(types,names,null);
            }
            public PrivateKey getPrivateKey(String id){return alias.equals(id)?pair.getPrivate():null;}
            public X509Certificate[] getCertificateChain(String id){return alias.equals(id)?new X509Certificate[]{cert}:null;}
            public String[] getClientAliases(String t,Principal[] names){return ec(t)?new String[]{alias}:null;}
            public String[] getServerAliases(String t,Principal[] names){return null;}
            public String chooseServerAlias(String t,Principal[] names,Socket s){return null;}
        }};
    }
    void valid(boolean cleanup)throws Exception{
        check(!closed&&now()<hardLimit&&now()<until&&(cleanup||!stopping));
        net.recheck(cm);
    }
    private String operation;
    volatile String state="invite";
    volatile long leftUntil;
    private int calls;
    private byte[] exchange(int stage,byte[] body,boolean cleanup)throws Exception{
        String leg=stage==0?"E":stage==1?"M":"R";
        phase=leg+"01 · WLAN und TLS-Kontext";
        valid(cleanup);
        SSLContext ctx=SSLContext.getInstance("TLSv1.3");
        ctx.init(stage==0?new KeyManager[0]:keys,new TrustManager[]{ticket.pinOnly()},null);
        try(Socket raw=new Socket(Proxy.NO_PROXY)){
            sockets.add(raw);
            try{
                valid(cleanup);
                phase=leg+"02 · WLAN-Bindung";
                net.network.bindSocket(raw);
                raw.bind(new InetSocketAddress(net.local,0));
                phase=leg+"03 · TCP";
                raw.connect(new InetSocketAddress(net.peer,NeutralApproval.PORT),5000);
                phase=leg+"04 · TLS-Socket";
                raw.setSoTimeout(6000);
                try(SSLSocket tls=(SSLSocket)ctx.getSocketFactory().createSocket(raw,net.peer.getHostAddress(),NeutralApproval.PORT,true)){
                    tls.setEnabledProtocols(new String[]{"TLSv1.3"});
                    phase=leg+"05 · TLS 1.3";
                    tls.startHandshake();
                    phase=leg+"06 · Zertifikate";
                    ticket.verify(tls.getSession(),stage!=0);
                    if(stage==0)body=new String(ticket.enroll(tls.getSession()),US_ASCII).replace("\\/","/").getBytes(US_ASCII);
                    if(stage==1)body=ticket.pending(tls.getSession(),operation);
                    check(body.length>0&&body.length<=1100000);
                    valid(cleanup);
                    phase=leg+"07 · Senden";
                    DataOutputStream out=new DataOutputStream(tls.getOutputStream());
                    out.writeInt(body.length);out.write(body);out.flush();
                    if(stage==0)Arrays.fill(body,(byte)0);
                    phase=leg+"08 · Antwort lesen";
                    tls.setSoTimeout((int)Math.max(1,Math.min(until-now(),cleanup?5000:stage==1?6000:120000)));
                    DataInputStream in=new DataInputStream(tls.getInputStream());
                    int n=in.readInt();check(n>0&&n<=32768);
                    byte[] data=new byte[n];in.readFully(data);valid(cleanup);
                    return data;
                }
            }finally{sockets.remove(raw);}
        }
    }
    // Serialized on Home's single worker. No retained TLS connection, retry or implicit approval.
    void begin()throws Exception{
        byte[] enrolled=exchange(0,null,false);
        phase="E09 · Anmeldebestätigung";
        ticket.enrolled(enrolled);
        hardLimit=now()+4000000L;
        pending("begin",null,null);
    }
    void pending(String op,List<byte[]> jpeg,JSONArray local)throws Exception{
        check(++calls<=180);
        String before=state;
        check(("invite".equals(before)&&"begin".equals(op))||
            ("phone".equals(before)&&"confirm".equals(op)&&now()<leftUntil)||
            (!"invite".equals(before)&&("status".equals(op)||"cancel".equals(op))));
        operation=op;
        long start=now();
        byte[] data=exchange(1,null,false);
        valid(false);
        phase="M09 · Freigaben";
        JSONObject reply=StrictReply.parse(data);
        check(Integer.valueOf("confirm".equals(op)?3:2).equals(reply.get("v")));
        if("cancel".equals(op)){
            check(reply.length()==2&&"cancelled".equals(reply.get("op")));
            state="cancelled";return;
        }
        if("confirm".equals(op)){
            synchronized(this){
                valid(false);
                grants=ticket.approved(reply,jpeg,local,start);
                until=Math.min(hardLimit,start+300000);
                state="active";
            }
            return;
        }
        check(reply.length()==5&&"pending".equals(reply.get("op"))&&ticket.fingerprint.equals(reply.get("peer")));
        Object next=reply.get("state"), ms=reply.get("remainingMs");
        check(Arrays.asList("pc","resume","phone").contains(next)&&ms instanceof Integer);
        check(!"phone".equals(before)||"phone".equals(next));
        check(!"resume".equals(before)||"phone".equals(next));
        check(!"invite".equals(before)||!"phone".equals(next));
        long left=(Integer)ms;
        check(left>0&&left<=("resume".equals(next)?60000:300000));
        // Conservative clock: an identical status can never extend its phase.
        long proposed=start+left;
        leftUntil=before.equals(next)?Math.min(leftUntil,proposed):proposed;
        state=(String)next;
        until=Math.min(hardLimit,Math.min(leftUntil+("pc".equals(next)?60000:0),start+360000));
    }
    private JSONObject request(byte[] data,boolean cleanup,JSONObject pins)throws Exception{
        JSONObject req=NeutralApproval.read(data);
        check(data.length<=16384||"review".equals(req.getString("op")));
        JSONObject reply=StrictReply.parse(exchange(2,data,cleanup));
        ReviewedWire.bind(req,reply);
        StrictReply.checkResult(req,reply,pins);
        valid(cleanup);
        return reply;
    }
    JSONObject run(int index,JSONObject pins)throws Exception{
        valid(false);
        long start=now();
        byte[] request=grants.confirmed(index);
        until=Math.min(hardLimit,start+120000);
        check(request.length<=16384);
        byte[] bytes=exchange(2,request,false);
        long received=now();
        JSONObject envelope=StrictReply.parse(bytes);
        valid(false);
        JSONObject reply=grants.result(index,envelope,pins,received);
        valid(false);
        until=Math.min(hardLimit,received+300000);
        return reply;
    }
    boolean end(boolean busy,JSONObject pins){
        stopping=true;
        try{
            if(grants==null)return false;
            if(busy)try{request(grants.cancel(),true,pins);return true;}catch(Exception ignored){}
            request(grants.revoke(),true,pins);
            return true;
        }catch(Exception e){return false;}
        finally{close();}
    }
    public void close(){
        closed=true;
        for(Socket s:sockets)try{s.close();}catch(Exception ignored){}
        synchronized(this){
            if(ticket!=null)ticket.close();
            if(grants!=null)grants.close();
            keys=null;
            try{store().deleteEntry(alias);}catch(Exception ignored){}
        }
    }
    boolean removed()throws Exception{return !store().containsAlias(alias);}
}
