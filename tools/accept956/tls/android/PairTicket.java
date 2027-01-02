package de.wingshelf.neutralcheck;

import java.io.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.security.cert.CertificateException;
import java.util.*;
import java.util.function.LongSupplier;
import javax.net.ssl.*;
import org.json.JSONObject;
import org.json.JSONArray;
import static java.nio.charset.StandardCharsets.US_ASCII;
import static de.wingshelf.neutralcheck.NeutralApproval.check;

/** Fixed synthetic pairing only. This object neither dials nor persists a credential. */
final class PairTicket implements AutoCloseable {
    private final byte[] pin,token;
    private final LongSupplier clock;
    private final long start;
    private int step;
    volatile String trustFailure;
    final String fingerprint;
    private final byte[] cert;
    PairTicket(String code,X509Certificate phone,LongSupplier clock)throws Exception{
        this.clock=clock;start=clock.getAsLong();
        check(code.matches("[A-Za-z0-9_-]{64}"));
        byte[] data=Base64.getUrlDecoder().decode(code);
        try{
            phone.checkValidity();phone.verify(phone.getPublicKey());
            check(phone.getPublicKey() instanceof java.security.interfaces.ECPublicKey);
            check(((java.security.interfaces.ECPublicKey)phone.getPublicKey()).getParams().getCurve().getField().getFieldSize()==256);
            cert=phone.getEncoded();check(cert.length>0&&cert.length<=4096);
            fingerprint=NeutralApproval.sha(cert);
            pin=Arrays.copyOf(data,32);token=Arrays.copyOfRange(data,32,48);
        }finally{Arrays.fill(data,(byte)0);}
    }
    private void live(int expected)throws Exception{
        long life=clock.getAsLong()-start;
        if(step!=expected||life<0||life>=(step<2?120000:780000)){close();throw new IOException("Inactive pairing");}
    }
    X509TrustManager pinOnly(){
        return new X509TrustManager(){
            public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}
            public void checkClientTrusted(X509Certificate[] c,String t)throws CertificateException{throw new CertificateException();}
            public void checkServerTrusted(X509Certificate[] c,String t)throws CertificateException{
                try{
                    trustFailure="Serverkette";
                    check(c!=null&&c.length==1);
                    trustFailure="Gültigkeitsdauer des Serverzertifikats";
                    try{c[0].checkValidity();}
                    catch(java.security.cert.CertificateNotYetValidException e){
                        trustFailure="Serverzertifikat noch nicht gültig";throw e;
                    }catch(java.security.cert.CertificateExpiredException e){
                        trustFailure="Serverzertifikat abgelaufen";throw e;
                    }
                    trustFailure="Signatur des Serverzertifikats";
                    c[0].verify(c[0].getPublicKey());
                    trustFailure="Serverfingerabdruck";
                    check(MessageDigest.isEqual(pin,MessageDigest.getInstance("SHA-256").digest(c[0].getEncoded())));
                    trustFailure=null;
                }catch(Exception bad){throw new CertificateException("Unexpected server");}
            }
        };
    }
    void verify(SSLSession session,boolean mutual)throws Exception{
        check("TLSv1.3".equals(session.getProtocol()));
        java.security.cert.Certificate[] chain=session.getPeerCertificates();
        check(chain.length==1);pinOnly().checkServerTrusted(new X509Certificate[]{(X509Certificate)chain[0]},"EC");
        java.security.cert.Certificate[] local=session.getLocalCertificates();
        if(mutual)check(local!=null&&local.length==1&&MessageDigest.isEqual(cert,local[0].getEncoded()));
        else check(local==null||local.length==0);
    }
    synchronized byte[] enroll(SSLSession session)throws Exception{
        live(0);step=-1;
        try{
            verify(session,false);
            byte[] body=new JSONObject().put("v",2).put("op","enroll")
                .put("certificate",Base64.getEncoder().encodeToString(cert))
                .put("token",Base64.getEncoder().encodeToString(token)).toString().getBytes(US_ASCII);
            check(body.length<=8192);step=1;return body;
        }finally{Arrays.fill(token,(byte)0);}
    }
    synchronized void enrolled(byte[] body)throws Exception{
        live(1);step=-1;
        JSONObject msg=NeutralApproval.read(body);
        check(msg.length()==3&&Integer.valueOf(2).equals(msg.get("v"))&&"enrolled".equals(msg.get("op"))
            &&fingerprint.equals(msg.get("peer")));
        step=2;
    }
    synchronized byte[] pending(SSLSession session,String op)throws Exception{
        live(2);verify(session,true);
        check(Arrays.asList("begin","status","confirm","cancel").contains(op));
        if("confirm".equals(op))step=3;
        return ("{\"op\":\"pending."+op+"\",\"v\":2}").getBytes(US_ASCII);
    }
    synchronized StagePlan approved(JSONObject receipt,List<byte[]> frames,JSONArray local,long start)throws Exception{
        live(3);step=4;
        return new StagePlan(receipt,fingerprint,frames,local,clock,start);
    }
    public synchronized void close(){step=-1;Arrays.fill(token,(byte)0);}
}
