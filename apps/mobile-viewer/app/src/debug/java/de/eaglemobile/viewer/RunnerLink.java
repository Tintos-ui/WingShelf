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
    private final String alias="ws-fixture-"+UUID.randomUUID();
    private final ExecutorService serial=Executors.newSingleThreadExecutor();
    private volatile boolean revoked;
    private volatile SSLSocket socket;
    private final byte[] challenge=new byte[32];
    private DataInputStream input;

    RunnerLink(Object scope){
        library=scope;
        grant=new AiReviewGrant(scope,SampleService.sample(),SystemClock.elapsedRealtime());
    }
    private void require(boolean ok)throws IOException{
        if(revoked||!ok)throw new IOException("Test grant unavailable");
    }
    private static KeyStore keys()throws Exception{
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);return store;
    }
    void close(){
        if(revoked)return;
        revoked=true;
        grant.cancel();
        SSLSocket active=socket;
        if(active!=null)new Thread(()->{try{active.close();}catch(IOException ignored){}},"fixture-close").start();
        serial.execute(()->{try{keys().deleteEntry(alias);}catch(Exception ignored){}});
        serial.shutdown();
    }
    void negotiate(String invitation,Runnable ready,Runnable failed){
        serial.execute(()->{
            try{
                KeyPairGenerator generator=KeyPairGenerator.getInstance("EC","AndroidKeyStore");
                generator.initialize(new KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_SIGN|KeyProperties.PURPOSE_VERIFY)
                    .setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1"))
                    // Conscrypt signs an already hashed TLS transcript via NONEwithECDSA.
                    // This ephemeral AndroidKeyStore key is exclusive to this one TLS attempt.
                    .setDigests(KeyProperties.DIGEST_SHA256,KeyProperties.DIGEST_NONE).build());
                PrivateKey privateKey=generator.generateKeyPair().getPrivate();
                X509Certificate client=(X509Certificate)keys().getCertificate(alias);
                client.verify(client.getPublicKey());
                require(invitation.matches("[0-9]{4,5}:[a-f0-9]{64}:[a-f0-9]{32}"));
                String[] parts=invitation.split(":");
                int port=Integer.parseInt(parts[0]);
                require(port>1023&&port<=65535);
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
                // Register only the public client certificate over server-authenticated TLS.
                SSLContext registration=SSLContext.getInstance("TLS");
                registration.init(new KeyManager[0],tm.getTrustManagers(),null);
                try(SSLSocket channel=connect(registration,port,pin)){
                    byte[] cert=client.getEncoded();
                    require(cert.length<=4096);
                    DataOutputStream out=new DataOutputStream(channel.getOutputStream());
                    out.write(hex(parts[2]));
                    out.writeShort(cert.length);
                    out.write(cert);
                    out.flush();
                    require(channel.getInputStream().read()==1);
                }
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
