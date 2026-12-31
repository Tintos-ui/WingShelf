package de.eaglemobile.viewer;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
public final class AiReviewGrantTest {
    static void deny(Runnable op){
        try{op.run();throw new AssertionError();}
        catch(IllegalStateException expected){}
    }
    public static void main(String[] args)throws Exception{
        byte[] data={1,2},other={2,1};
        Object scope=new Object();
        AiReviewGrant g=new AiReviewGrant(scope,data,100);
        String nonce=g.nonce;
        deny(()->g.send(scope,11,nonce,data,101));
        g.verify(scope,11,nonce,102);
        deny(()->g.send(new Object(),11,nonce,data,103));
        deny(()->g.send(scope,12,nonce,data,103));
        deny(()->g.send(scope,11,"old",data,103));
        deny(()->g.send(scope,11,nonce,other,103));
        AtomicInteger sent=new AtomicInteger();
        Runnable go=()->{try{g.send(scope,11,nonce,data,104);sent.incrementAndGet();}catch(IllegalStateException ignored){}};
        Thread one=new Thread(go),two=new Thread(go);one.start();two.start();one.join();two.join();
        assert sent.get()==1;
        deny(()->g.accept(scope,11,nonce,other,105));
        deny(()->g.accept(scope,12,nonce,data,105));
        g.accept(scope,11,nonce,data,105);
        deny(()->g.accept(scope,11,nonce,data,106));
        AiReviewGrant expired=new AiReviewGrant(scope,data,100);
        deny(()->expired.verify(scope,11,expired.nonce,60100));
        deny(()->expired.verify(scope,11,expired.nonce,99));
        AiReviewGrant stopped=new AiReviewGrant(scope,data,100);
        assert !stopped.nonce.equals(nonce);
        stopped.verify(scope,11,stopped.nonce,102);
        stopped.send(scope,11,stopped.nonce,data,103);
        stopped.cancel();
        deny(()->stopped.accept(scope,11,stopped.nonce,data,104));
        deny(()->new AiReviewGrant(scope,new byte[1048577],100));
    }
}
