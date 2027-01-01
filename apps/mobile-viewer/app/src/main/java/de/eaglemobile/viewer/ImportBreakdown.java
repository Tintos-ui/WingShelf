package de.eaglemobile.viewer;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

/** A provider may stall. Never queue another lookup or occupy a storage worker. */
final class ImportBreakdown {
    private static final int LIMIT=32;
    private static final ThreadPoolExecutor worker=new ThreadPoolExecutor(0,1,15,TimeUnit.SECONDS,
        new SynchronousQueue<>(),task->{
            Thread thread=new Thread(task,"Import types");
            thread.setDaemon(true);
            return thread;
        });

    static boolean submit(Runnable task){
        try{worker.execute(task);return true;}
        catch(RejectedExecutionException busy){return false;}
    }

    static <T> String describe(Collection<T> items,Function<T,String> lookup,AtomicBoolean closed){
        int gifs=0,images=0,videos=0,other=0,checked=0;
        for(T item:items){
            if(closed.get())return null;
            if(checked==LIMIT)break;
            String type=null;
            try{type=lookup.apply(item);}catch(RuntimeException unavailable){}
            type=type==null?"":type.toLowerCase(Locale.ROOT);
            if(type.equals("image/gif"))gifs++;
            else if(type.startsWith("image/")&&!type.equals("image/*"))images++;
            else if(type.startsWith("video/"))videos++;
            else other++;
            checked++;
        }
        if(closed.get())return null;
        List<String> parts=new ArrayList<>();
        if(gifs>0)parts.add(gifs+(gifs==1?" GIF":" GIFs"));
        if(images>0)parts.add(images+(images==1?" other image":" other images"));
        if(videos>0)parts.add(videos+(videos==1?" video":" videos"));
        if(other>0)parts.add(other+" other or unknown");
        return (checked<items.size()?"Reported types (first "+checked+" only)":"Reported types")
            +"\n"+String.join(" · ",parts);
    }
}
