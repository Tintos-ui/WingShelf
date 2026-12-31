package de.eaglemobile.viewer;

import android.os.SystemClock;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.io.*;
import java.net.*;

import java.security.*;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.ECGenParameterSpec;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.*;
import javax.net.ssl.*;

/** Debug-only, disposable emulator. No address, file or prompt supplied by the caller. */
final class RunnerLink {

    private final Object library;
    private final AiReviewGrant grant;
    private String alias;
    private final android.content.Context app;
    private final String scope;
    private String record;
    private volatile boolean retained;
    private final boolean reusing;
    private static final long TTL=300000;
    private static String hash(String text)throws Exception{
        byte[] raw=MessageDigest.getInstance("SHA-256").digest(text.getBytes("UTF-8"));
        StringBuilder out=new StringBuilder();
        for(byte b:raw)out.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
        return out.toString();
    }
    private static File file(android.content.Context app,String scope)throws Exception{
        return new File(app.getNoBackupFilesDir(),"lab-peer-"+hash(scope));
    }
    static boolean known(android.content.Context app,String scope){
        try{return file(app,scope).exists();}catch(Exception error){return false;}
    }
    private static String read(android.content.Context app,String scope)throws Exception{
        File f=file(app,scope);
        if(!f.isFile()||f.length()>256)throw new IOException();
        String row=new String(java.nio.file.Files.readAllBytes(f.toPath()),"US-ASCII");
        if(!row.matches("[0-9]{4,5}:[0-9a-f]{64}:[0-9]{1,17}:[0-9]{1,10}:[0-9a-f-]{36}"))throw new IOException();
        return row;
    }
    private static String keyName(String scope,String row)throws Exception{
        return "ws-fixture-"+hash(scope+"|"+row);
    }
    static boolean validAt(long start,int boot,long now,int currentBoot){
        return start>=0&&boot>=0&&boot==currentBoot&&now>=start&&now-start<TTL;
    }
    private int boot()throws Exception{
        return android.provider.Settings.Global.getInt(app.getContentResolver(),android.provider.Settings.Global.BOOT_COUNT);
    }
    private void valid()throws Exception{
        String[] fields=record.split(":");
        require(validAt(Long.parseLong(fields[2]),Integer.parseInt(fields[3]),SystemClock.elapsedRealtime(),boot()));
        if(reusing)require(read(app,scope).equals(record)&&keys().containsAlias(alias));
    }
    static boolean forget(android.content.Context app,String scope){
        try{
            File f=file(app,scope);
            if(!f.exists())return true;
            String row;
            try{row=read(app,scope);}catch(IOException malformed){return f.delete();}
            KeyStore k=keys();
            String name=keyName(scope,row);
            k.deleteEntry(name);
            return !k.containsAlias(name)&&f.delete();
        }catch(Exception e){return false;}
    }
    synchronized boolean remember(){
        try{
            valid();
            require(!reusing&&!known(app,scope)&&keys().containsAlias(alias));
            File target=file(app,scope);
            File tmp=File.createTempFile("lab-peer-",".tmp",target.getParentFile());
            try{
                java.nio.file.Files.write(tmp.toPath(),record.getBytes("US-ASCII"));
                java.nio.file.Files.move(tmp.toPath(),target.toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE);
                retained=true;
                return true;
            }finally{tmp.delete();}
        }catch(Exception e){return false;}
    }
    private final ExecutorService serial=Executors.newSingleThreadExecutor();
    private volatile boolean revoked;
    private volatile SSLSocket socket;
    private final byte[] challenge=new byte[32];
    private DataInputStream input;

    RunnerLink(android.content.Context context,Connection scope,boolean reconnect){
        app=context.getApplicationContext();this.scope=scope.deviceId;
        reusing=reconnect;retained=reconnect;
        library=scope;
        grant=new AiReviewGrant(scope,SampleService.sample(),SystemClock.elapsedRealtime());
    }
    private void require(boolean ok)throws IOException{
        if(revoked||!ok)throw new IOException("Test grant unavailable");
    }
    private static KeyStore keys()throws Exception{
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);return store;
    }
    synchronized void close(){
        if(revoked)return;
        revoked=true;
        grant.cancel();
        SSLSocket active=socket;
        if(active!=null)new Thread(()->{try{active.close();}catch(IOException ignored){}},"fixture-close").start();
        serial.execute(()->{try{if(!retained&&alias!=null)keys().deleteEntry(alias);}catch(Exception ignored){}});
        serial.shutdown();
    }
    void negotiate(String invitation,Runnable ready,Runnable failed){
        serial.execute(()->{
            try{
                require(((Connection)library).local());
                if(reusing){
                    require(invitation==null);
                    record=read(app,scope);
                }else{
                    require(invitation.matches("[0-9]{4,5}:[a-f0-9]{64}:[a-f0-9]{32}"));
                    record=invitation.substring(0,invitation.lastIndexOf(':'))+":"+SystemClock.elapsedRealtime()+":"+boot()+":"+UUID.randomUUID();
                }
                alias=keyName(scope,record);
                valid();
                String[] parts=record.split(":");
                int port=Integer.parseInt(parts[0]);
                require(port>1023&&port<=65535);
                if(!reusing){
                    KeyPairGenerator generator=KeyPairGenerator.getInstance("EC","AndroidKeyStore");
                    generator.initialize(new KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_SIGN|KeyProperties.PURPOSE_VERIFY)
                        .setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1"))
                        // Conscrypt signs an already hashed TLS transcript via NONEwithECDSA.
                        // This ephemeral AndroidKeyStore key is exclusive to the scoped test peer.
                        .setDigests(KeyProperties.DIGEST_SHA256,KeyProperties.DIGEST_NONE).build());
                    generator.generateKeyPair();
                }
                PrivateKey privateKey=(PrivateKey)keys().getKey(alias,null);
                X509Certificate client=(X509Certificate)keys().getCertificate(alias);
                client.checkValidity();
                client.verify(client.getPublicKey());
                byte[] pin;
                // Fetch untrusted public DER first. Send nothing until the exact invitation pin matches.
                try(Socket probe=new Socket()){
                    probe.connect(new InetSocketAddress("10.0.2.2",port),4000);
                    probe.setSoTimeout(4000);
                    DataInputStream wire=new DataInputStream(probe.getInputStream());
                    int n=wire.readUnsignedShort();
                    require(n>0&&n<=4096);
                    pin=new byte[n];
                    wire.readFully(pin);
                    require(Arrays.equals(MessageDigest.getInstance("SHA-256").digest(pin),hex(parts[1])));
                }
                X509Certificate server=(X509Certificate)CertificateFactory.getInstance("X.509")
                    .generateCertificate(new ByteArrayInputStream(pin));
                server.checkValidity();
                KeyStore trust=KeyStore.getInstance(KeyStore.getDefaultType());
                trust.load(null,null);trust.setCertificateEntry("fixture",server);
                TrustManagerFactory tm=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
                tm.init(trust);
                SSLContext ctx=SSLContext.getInstance("TLS");
                ctx.init(new KeyManager[]{new Identity(alias,privateKey,client)},tm.getTrustManagers(),null);
                if(!reusing){
                    // Register only the public client certificate over server-authenticated TLS.
                    SSLContext registration=SSLContext.getInstance("TLS");
                    registration.init(new KeyManager[0],tm.getTrustManagers(),null);
                    try(SSLSocket channel=connect(registration,port,pin)){
                        byte[] cert=client.getEncoded();
                        require(cert.length<=4096);
                        DataOutputStream out=new DataOutputStream(channel.getOutputStream());
                        out.write(hex(invitation.split(":")[2]));
                        out.writeShort(cert.length);
                        out.write(cert);
                        out.flush();
                        require(channel.getInputStream().read()==1);
                    }
                }
                valid();
                SSLSocket tls=connect(ctx,port,pin);
                input=new DataInputStream(tls.getInputStream());
                byte[] header=new byte[8];input.readFully(header);
                require(Arrays.equals(header,"WS-LAB-1".getBytes("US-ASCII")));
                input.readFully(challenge);
                grant.verify(library,port,grant.nonce,SystemClock.elapsedRealtime());
                ready.run();
            }catch(Exception e){
                Throwable cause=e;
                for(int i=0;i<6&&cause.getCause()!=null;i++)cause=cause.getCause();
                android.util.Log.i("WingShelfViewer","Fixture link "+e.getClass().getSimpleName()+" / "+cause.getClass().getSimpleName());
                failed.run();
            }
        });
    }
    private static byte[] hex(String s){
        byte[] data=new byte[s.length()/2];
        for(int i=0;i<data.length;i++)data[i]=(byte)Integer.parseInt(s.substring(2*i,2*i+2),16);
        return data;
    }
    private SSLSocket connect(SSLContext ctx,int port,byte[] pin)throws Exception{
        Socket transport=new Socket();
        SSLSocket tls;
        try {
            transport.connect(new InetSocketAddress("10.0.2.2",port),4000);
            tls=(SSLSocket)ctx.getSocketFactory().createSocket(transport,"10.0.2.2",port,true);
        }catch(Exception e){transport.close();throw e;}
        socket=tls;
        if(revoked){tls.close();throw new IOException();}
        tls.setEnabledProtocols(new String[]{"TLSv1.3"});
        SSLParameters options=tls.getSSLParameters();
        options.setEndpointIdentificationAlgorithm("HTTPS");
        tls.setSSLParameters(options);
        tls.setSoTimeout(6000);
        tls.startHandshake();
        SSLSession session=tls.getSession();
        require("TLSv1.3".equals(session.getProtocol())&&Arrays.equals(pin,session.getPeerCertificates()[0].getEncoded()));
        return tls;
    }
    void send(Object scope,Runnable done,Runnable failed){
        serial.execute(()->{
            try{
                byte[] bytes=SampleService.sample();
                SSLSocket tls=socket;
                valid();
                grant.send(scope,tls.getPort(),grant.nonce,bytes,SystemClock.elapsedRealtime());
                require(scope==library);
                OutputStream out=tls.getOutputStream();
                out.write(challenge);out.write(bytes);out.flush();
                byte[] nonce=new byte[32],digest=new byte[32];
                input.readFully(nonce);input.readFully(digest);
                require(Arrays.equals(challenge,nonce)&&MessageDigest.isEqual(digest,MessageDigest.getInstance("SHA-256").digest(bytes)));
                grant.accept(scope,tls.getPort(),grant.nonce,bytes,SystemClock.elapsedRealtime());
                done.run();
            }catch(Exception e){failed.run();}
        });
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
