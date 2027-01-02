package de.eaglemobile.viewer;

import java.io.*;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.*;

/** Immutable manifest and explicit single-use approval. The engine cannot add resource URLs. */
final class DashReview {
    private static final int LIMIT=65536;
    private final byte[] manifest;
    private final List<URI> allowed;
    private final BooleanSupplier active;
    private final LongSupplier clock;
    private final long started;
    private final HlsVod.Fetch network;
    final URI address;
    final String sha256;
    final long durationMs;
    final int segments;
    private boolean consumed;

    private static void check(boolean ok)throws IOException{
        if(!ok)throw new CaptureSource.Problem("Stream review expired or changed. Check the link again.");
    }
    DashReview(URI address,HlsVod.Fetch network,BooleanSupplier active,LongSupplier clock)throws IOException{
        this.address=address;this.network=network;this.active=active;this.clock=clock;
        check(active.getAsBoolean()&&DashVod.manifest(address)&&CaptureSource.checked(address.toASCIIString()).equals(address));
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        int n=network.get(address,out,LIMIT,()->!active.getAsBoolean(),unused->{});
        check(n>0&&n<=LIMIT&&n==out.size()&&active.getAsBoolean());
        manifest=out.toByteArray();
        String text=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(manifest)).toString();
        DashVod plan=DashVod.parse(address,text.startsWith("\uFEFF")?text.substring(1):text);
        durationMs=plan.ms;
        allowed=new ArrayList<>(plan.video);allowed.addAll(plan.audio);
        segments=allowed.size()-2;
        try{
            StringBuilder hash=new StringBuilder();
            for(byte b:MessageDigest.getInstance("SHA-256").digest(manifest))
                hash.append(String.format(Locale.ROOT,"%02x",b&255));
            sha256=hash.toString();
        }catch(java.security.NoSuchAlgorithmException missing){throw new IOException(missing);}
        started=clock.getAsLong();
    }
    synchronized HlsVod.Fetch approve(URI current)throws IOException{
        check(!consumed);consumed=true;
        long age=clock.getAsLong()-started;
        check(active.getAsBoolean()&&age>=0&&age<120000000000L&&address.toASCIIString().equals(current.toASCIIString()));
        return new HlsVod.Fetch(){
            private int next=-1;
            private boolean failed;
            public synchronized int get(URI uri,OutputStream target,int max,BooleanSupplier stop,IntConsumer progress)throws IOException{
                check(!failed);failed=true;
                check(!stop.getAsBoolean()&&active.getAsBoolean()&&next<allowed.size());
                int n;
                if(next<0){
                    check(address.equals(uri)&&max>=manifest.length);
                    target.write(manifest);n=manifest.length;
                }else{
                    check(allowed.get(next).toASCIIString().equals(uri.toASCIIString()));
                    n=network.get(uri,target,max,()->stop.getAsBoolean()||!active.getAsBoolean(),progress);
                }
                check(!stop.getAsBoolean()&&active.getAsBoolean()&&n>0&&n<=max);
                next++;failed=false;
                return n;
            }
        };
    }
}
