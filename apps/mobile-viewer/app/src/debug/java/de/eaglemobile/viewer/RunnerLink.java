package de.eaglemobile.viewer;

import android.os.SystemClock;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.io.*;
import java.net.*;
import java.nio.file.*;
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
    private final Path root;
    private final Object library;
    private final AiReviewGrant grant;
    private final String alias="ws-fixture-"+UUID.randomUUID();
    private final ExecutorService serial=Executors.newSingleThreadExecutor();
    private volatile boolean revoked;
    private volatile SSLSocket socket;
    private final byte[] challenge=new byte[32];
    private DataInputStream input;

    RunnerLink(File files,Object scope){
        root=files.toPath();library=scope;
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
    void negotiate(Runnable ready,Runnable failed){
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
                Path reply=root.resolve("bridge-reply"),draft=root.resolve("bridge-draft");
                Files.deleteIfExists(reply);
                Files.write(draft,("offer "+Base64.encodeToString(client.getEncoded(),Base64.NO_WRAP)).getBytes("US-ASCII"));
                Files.move(draft,root.resolve("bridge-offer"),StandardCopyOption.ATOMIC_MOVE);
                long deadline=SystemClock.elapsedRealtime()+7500;
                while(!Files.exists(reply)){
                    require(SystemClock.elapsedRealtime()<deadline);
                    Thread.sleep(40);
                }
                require(Files.size(reply)<8192);
                String[] response=new String(Files.readAllBytes(reply),"US-ASCII").split(" ");
                Files.delete(reply);
                require(response.length==2);
                int port=Integer.parseInt(response[0]);
                require(port>1023&&port<65536);
                byte[] pin=Base64.decode(response[1],Base64.NO_WRAP);
                X509Certificate server=(X509Certificate)CertificateFactory.getInstance("X.509")
                    .generateCertificate(new ByteArrayInputStream(pin));
                server.checkValidity();
                KeyStore trust=KeyStore.getInstance(KeyStore.getDefaultType());
                trust.load(null,null);trust.setCertificateEntry("fixture",server);
                TrustManagerFactory tm=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
                tm.init(trust);
                SSLContext ctx=SSLContext.getInstance("TLS");
                ctx.init(new KeyManager[]{new Identity(alias,privateKey,client)},tm.getTrustManagers(),null);
                Socket transport=new Socket();
                SSLSocket tls;
                try {
                    transport.connect(new InetSocketAddress("10.0.2.2",port),4000);
                    tls=(SSLSocket)ctx.getSocketFactory().createSocket(transport,"10.0.2.2",port,true);
                }catch(Exception e){transport.close();throw e;}
                socket=tls;
                if(revoked){tls.close();return;}
                tls.setEnabledProtocols(new String[]{"TLSv1.3"});
                SSLParameters options=tls.getSSLParameters();
                options.setEndpointIdentificationAlgorithm("HTTPS");
                tls.setSSLParameters(options);
                tls.setSoTimeout(6000);
                tls.startHandshake();
                SSLSession session=tls.getSession();
                require("TLSv1.3".equals(session.getProtocol())&&Arrays.equals(pin,session.getPeerCertificates()[0].getEncoded()));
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
