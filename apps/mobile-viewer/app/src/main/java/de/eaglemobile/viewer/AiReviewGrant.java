package de.eaglemobile.viewer;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.UUID;

/** One reviewed request. Endpoint authentication belongs to the transport. */
final class AiReviewGrant {
    private enum Phase { NEW, VERIFIED, SENT, CLOSED }
    private Phase phase=Phase.NEW;
    private final Object scope;
    private final byte[] digest;
    private final long created;
    private int peer=-1;
    final String nonce=UUID.randomUUID().toString();

    private static void require(boolean ok){if(!ok)throw new IllegalStateException("Review expired or changed");}
    private static byte[] hash(byte[] bytes){
        require(bytes!=null&&bytes.length>0&&bytes.length<=1048576);
        try{return MessageDigest.getInstance("SHA-256").digest(bytes);}
        catch(NoSuchAlgorithmException impossible){throw new AssertionError(impossible);}
    }
    AiReviewGrant(Object scope,byte[] bytes,long now){
        require(scope!=null&&now>=0);
        this.scope=scope;created=now;digest=hash(bytes);
    }
    private void check(Object current,String challenge,long now,Phase expected){
        require(current==scope&&nonce.equals(challenge)&&phase==expected&&now>=created&&now-created<60000);
    }
    synchronized void verify(Object current,int uid,String challenge,long now){
        check(current,challenge,now,Phase.NEW);
        require(uid>=0);peer=uid;phase=Phase.VERIFIED;
    }
    synchronized void send(Object current,int uid,String challenge,byte[] data,long now){
        check(current,challenge,now,Phase.VERIFIED);
        require(uid==peer&&MessageDigest.isEqual(digest,hash(data)));
        phase=Phase.SENT;
    }
    synchronized void accept(Object current,int uid,String challenge,byte[] data,long now){
        check(current,challenge,now,Phase.SENT);
        require(uid==peer&&MessageDigest.isEqual(digest,hash(data)));
        phase=Phase.CLOSED;
    }
    synchronized void cancel(){phase=Phase.CLOSED;}
}
