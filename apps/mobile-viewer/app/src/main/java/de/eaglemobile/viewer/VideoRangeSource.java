package de.eaglemobile.viewer;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.function.BooleanSupplier;

    /** Random access backed by authenticated, strictly validated HTTP ranges.
     * Each request is capped and the total transfer is bounded. This avoids
     * fetching entire large videos just to display one small still.
     */
final class VideoRangeSource implements Closeable {
        private static final int BLOCK=1024*1024,MAX_READ=24*1024*1024;
        interface Opener {HttpURLConnection open(URL url)throws IOException;}
        private final Opener opener;
        private final boolean playback;
        private final Connection bound;private final String id;private final BooleanSupplier active;
        private final long deadline=System.nanoTime()+15_000_000_000L;
        final long length;final String etag;
        private final LinkedHashMap<Long,byte[]> blocks=new LinkedHashMap<>(4,.75f,true);
        private int readBytes=0,requests=0;private boolean closed=false;
        VideoRangeSource(Connection bound,String id,BooleanSupplier active)throws IOException{
            this(bound,id,active,url->(HttpURLConnection)url.openConnection(Proxy.NO_PROXY));
        }
        VideoRangeSource(Connection bound,String id,BooleanSupplier active,Opener opener)throws IOException{
            this(bound,id,active,opener,false);
        }
        // Playback keeps the same request, origin, revision and memory bounds. Only
        // still extraction has a cumulative time/byte budget for the entire job.
        VideoRangeSource(Connection bound,String id,BooleanSupplier active,Opener opener,boolean playback)throws IOException{
            this.opener=opener;this.playback=playback;
            if(!Connection.validBase(bound.base)||!OfflineStore.id(id)||!Connection.secret(bound.token))throw new IOException("Invalid video source");
            this.bound=bound;this.id=id;this.active=active;
            HttpURLConnection c=open("HEAD");
            try{
                if(c.getResponseCode()!=200||c.getContentType()==null||!c.getContentType().startsWith("video/"))throw new IOException("Video unavailable");
                length=c.getContentLengthLong();if(length<=0)throw new IOException("Unknown media length");
                String e=c.getHeaderField("ETag");etag=e!=null&&e.matches("\"[a-f0-9-]{1,100}\"")?e:null;
            }finally{c.disconnect();}
        }
        private void check()throws IOException{if(closed||!active.getAsBoolean()||(!playback&&System.nanoTime()>deadline))throw new IOException("Video request cancelled");}
        private HttpURLConnection open(String method)throws IOException{
            check();
            HttpURLConnection c=opener.open(new URL(bound.base+"/api/media/"+id));
            c.setInstanceFollowRedirects(false);c.setUseCaches(false);c.setConnectTimeout(2500);c.setReadTimeout(3500);
            c.setRequestMethod(method);c.setRequestProperty("Authorization","Bearer "+bound.token);c.setRequestProperty("Accept-Encoding","identity");
            return c;
        }
        private byte[] block(long start)throws IOException{
            byte[] prior=blocks.get(start);if(prior!=null)return prior;
            int n=(int)Math.min(BLOCK,length-start);
            if(n<=0||(!playback&&(++requests>32||readBytes>MAX_READ-n)))throw new IOException("Preview read limit");
            if(!playback)readBytes+=n;
            HttpURLConnection c=open("GET");
            try{
                long end=start+n-1;
                c.setRequestProperty("Range","bytes="+start+"-"+end);
                if(c.getResponseCode()!=206||!validRange(c.getHeaderField("Content-Range"),start,end,length)
                   ||c.getContentLengthLong()!=n||(etag!=null&&!etag.equals(c.getHeaderField("ETag"))))throw new IOException("Invalid media range");
                byte[] result=new byte[n];int got=0;
                try(InputStream in=c.getInputStream()){
                    while(got<n){check();int k=in.read(result,got,n-got);if(k<0)throw new EOFException("Incomplete media range");if(k==0)throw new IOException("Empty media range");got+=k;}
                }
                blocks.put(start,result);while(blocks.size()>4)blocks.remove(blocks.keySet().iterator().next());
                return result;
            }finally{c.disconnect();}
        }
        static boolean validRange(String header,long start,long end,long size){return ("bytes "+start+"-"+end+"/"+size).equals(header);}
        public synchronized int readAt(long position,byte[] buffer,int offset,int size)throws IOException{
            check();if(position<0||offset<0||size<0||offset>buffer.length-size)throw new IOException("Invalid media read");
            if(size==0)return 0;if(position>=length)return -1;
            int total=(int)Math.min(size,length-position),copied=0;
            while(copied<total){long at=position+copied,start=at/BLOCK*BLOCK;byte[] b=block(start);int from=(int)(at-start),n=Math.min(total-copied,b.length-from);System.arraycopy(b,from,buffer,offset+copied,n);copied+=n;}
            return copied;
        }
        public long getSize(){return length;}
        @Override public synchronized void close(){closed=true;blocks.clear();}
    }
