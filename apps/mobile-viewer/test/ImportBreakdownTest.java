package de.eaglemobile.viewer;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

public final class ImportBreakdownTest {
    public static void main(String[] args)throws Exception{
        List<Integer> rows=new ArrayList<>();
        for(int i=0;i<500;i++)rows.add(i);
        AtomicBoolean closed=new AtomicBoolean();
        AtomicInteger calls=new AtomicInteger();
        String summary=ImportBreakdown.describe(rows,i->{
            calls.incrementAndGet();
            switch(i){
                case 0:return "IMAGE/GIF";
                case 1:return "image/png";
                case 2:return "video/mp4";
                case 3:throw new SecurityException();
                case 4:return "application/pdf";
                default:return null;
            }
        },closed);
        assert calls.get()==32 && rows.size()==500;
        assert summary.equals("Reported types (first 32 only)\n1 GIF · 1 other image · 1 video · 29 other or unknown"):summary;
        assert ImportBreakdown.describe(rows.subList(0,32),i->"image/gif",closed).equals("Reported types\n32 GIFs");
        assert ImportBreakdown.describe(rows.subList(0,2),i->"image/*",closed).endsWith("2 other or unknown");
        CountDownLatch started=new CountDownLatch(1),release=new CountDownLatch(1),finished=new CountDownLatch(1);
        AtomicReference<String> result=new AtomicReference<>("pending");
        calls.set(0);
        assert ImportBreakdown.submit(()->{
            result.set(ImportBreakdown.describe(rows,i->{
                calls.incrementAndGet();started.countDown();
                try{release.await(5,TimeUnit.SECONDS);}catch(InterruptedException e){throw new AssertionError(e);}
                return "image/png";
            },closed));
            finished.countDown();
        });
        assert started.await(5,TimeUnit.SECONDS);
        try{
            closed.set(true);
            assert !ImportBreakdown.submit(()->{throw new AssertionError("Queued another provider");});
        }finally{release.countDown();}
        assert finished.await(5,TimeUnit.SECONDS);
        assert calls.get()==1 && result.get()==null;
    }
}
