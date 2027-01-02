package de.eaglemobile.viewer;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.*;
import javax.net.ssl.*;
import org.json.*;

/** Foreground only. One pinned, mutually authenticated channel over USB loopback. */
final class VisionLink implements Closeable {
    private volatile Socket active;
    private volatile boolean closed;
    private volatile SSLSocket channel;
    private int seq;
    private ModelRoute route;
    private boolean loaded;
    private final int port;
    private final boolean allowMedia;
    VisionLink(int port,boolean allowMedia){this.port=port;this.allowMedia=allowMedia;}
    static void require(boolean ok)throws IOException{if(!ok)throw new IOException("Invalid AI session");}
    public void close(){
        closed=true;
        try{if(channel!=null)channel.close();}catch(IOException ignored){}
        try{if(active!=null)active.close();}catch(IOException ignored){}
    }
    private Socket connect()throws Exception{
        Socket s=new Socket();
        active=s;
        if(closed){s.close();throw new IOException();}
        s.connect(new InetSocketAddress("127.0.0.1",port),5000);
        s.setSoTimeout(10000);
        return s;
    }
    private SSLSocket handshake(Socket raw,TrustManager[] tm,KeyManager[] keys,byte[] pinned)throws Exception{
        SSLContext ctx=SSLContext.getInstance("TLS");
        ctx.init(keys,tm,null);
        SSLSocket sock=(SSLSocket)ctx.getSocketFactory().createSocket(raw,"127.0.0.1",port,true);
        sock.setEnabledProtocols(new String[]{"TLSv1.3"});
        sock.startHandshake();
        require(Arrays.equals(sock.getSession().getPeerCertificates()[0].getEncoded(),pinned)&&!closed);
        return sock;
    }
    private JSONObject exchange(SSLSocket sock,JSONObject obj,int seconds)throws Exception{
        require(!closed);
        byte[] body=obj.toString().getBytes(StandardCharsets.UTF_8);
        require(body.length<=1100000);
        sock.setSoTimeout(seconds*1000);
        DataOutputStream out=new DataOutputStream(sock.getOutputStream());
        out.writeInt(body.length);out.write(body);out.flush();
        DataInputStream in=new DataInputStream(sock.getInputStream());
        int n=in.readInt();
        require(n>0&&n<=32768);
        byte[] bytes=new byte[n];in.readFully(bytes);require(!closed);
        return new JSONObject(new String(bytes,StandardCharsets.UTF_8));
    }
    private Object request(JSONObject obj,int seconds)throws Exception{
        JSONObject answer=exchange(channel,obj.put("seq",++seq),seconds);
        require(answer.length()==2&&Integer.valueOf(seq).equals(answer.get("seq")));
        return answer.get("result");
    }
    JSONArray pair(String code,PrivateKey key,X509Certificate client)throws Exception{
        require(channel==null&&code.matches("[0-9A-Za-z_-]{64}"));
        byte[] invitation=Base64.getUrlDecoder().decode(code);
        require(invitation.length==48);
        TrustManager[] trust;
        byte[] der;
        try(Socket raw=connect()){
            DataInputStream first=new DataInputStream(raw.getInputStream());
            int n=first.readUnsignedShort();require(n>0&&n<=4096);
            der=new byte[n];first.readFully(der);
            require(MessageDigest.isEqual(Arrays.copyOf(invitation,32),MessageDigest.getInstance("SHA-256").digest(der)));
            X509Certificate server=(X509Certificate)CertificateFactory.getInstance("X.509")
                    .generateCertificate(new ByteArrayInputStream(der));
            server.checkValidity();server.verify(server.getPublicKey());
            KeyStore store=KeyStore.getInstance(KeyStore.getDefaultType());
            store.load(null,null);store.setCertificateEntry("session",server);
            TrustManagerFactory tm=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tm.init(store);trust=tm.getTrustManagers();
            try(SSLSocket tls=handshake(raw,trust,new KeyManager[0],der)){
                JSONObject hello=new JSONObject().put("token",Base64.getEncoder().encodeToString(Arrays.copyOfRange(invitation,32,48)))
                        .put("certificate",Base64.getEncoder().encodeToString(client.getEncoded()));
                JSONObject receipt=exchange(tls,hello,10);
                require(receipt.length()==1&&Boolean.TRUE.equals(receipt.get("ok")));
            }
        }
        channel=handshake(connect(),trust,new KeyManager[]{new Identity("session",key,client)},der);
        JSONArray result=(JSONArray)request(new JSONObject().put("op","list"),50);
        route=new ModelRoute(result);
        return result;
    }
    void load(JSONObject choice)throws Exception{
        require(!closed&&route!=null&&seq==1);
        JSONObject allowed=route.select(ModelRoute.Role.VISION,choice);
        require(Boolean.TRUE.equals(request(new JSONObject().put("op","load").put("model",allowed),215)));
        loaded=true;
    }
    JSONObject analyze(List<byte[]> images)throws Exception{
        require(!closed&&allowMedia&&loaded&&seq<16&&images.size()>=1&&images.size()<=3);
        JSONArray encoded=new JSONArray();
        for(byte[] data:images){
            require(data.length<=240000);
            encoded.put(Base64.getEncoder().encodeToString(data));
        }
        JSONObject reply=(JSONObject)request(new JSONObject().put("op","review")
                .put("model",route.selected(ModelRoute.Role.VISION)).put("images",encoded),160);
        require(reply.length()==3);
        text(reply.get("title"),120);text(reply.get("description"),500);
        JSONArray tags=reply.getJSONArray("tags");require(tags.length()<=12);
        for(int i=0;i<tags.length();i++){
            String tag=text(tags.get(i),48);
            require(!tag.trim().isEmpty()&&!tag.contains(","));
        }
        return reply;
    }
    private String text(Object o,int max)throws IOException{
        require(o instanceof String&&((String)o).length()<=max&&!((String)o).matches("(?s).*[\\p{Cc}\\p{Cf}].*"));
        return (String)o;
    }
    private static final class Identity extends X509ExtendedKeyManager {
        private final String alias;
        private final PrivateKey key;
        private final X509Certificate certificate;
        Identity(String name,PrivateKey k,X509Certificate c){alias=name;key=k;certificate=c;}
        public String[] getClientAliases(String type,Principal[] issuers){return "EC".equals(type)?new String[]{alias}:null;}
        public String chooseClientAlias(String[] types,Principal[] issuers,Socket s){return alias;}
        public String chooseEngineClientAlias(String[] types,Principal[] issuers,SSLEngine e){return alias;}
        public String[] getServerAliases(String type,Principal[] issuers){return null;}
        public String chooseServerAlias(String type,Principal[] issuers,Socket s){return null;}
        public X509Certificate[] getCertificateChain(String name){return alias.equals(name)?new X509Certificate[]{certificate}:null;}
        public PrivateKey getPrivateKey(String name){return alias.equals(name)?key:null;}
    }
}
