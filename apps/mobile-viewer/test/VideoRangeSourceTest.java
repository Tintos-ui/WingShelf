package de.eaglemobile.viewer;
import java.io.*;
import java.net.*;
import java.util.concurrent.atomic.AtomicBoolean;

public final class VideoRangeSourceTest {
    static final int SIZE=2*1024*1024+31;
    static final String TAG="\"20001f-abc\"";
    static final String TOKEN=OfflineSyncTest.repeat("a",64);
    static class Fake extends HttpURLConnection {
        final String failure;long start,end;
        Fake(URL u,String failure){super(u);this.failure=failure;}
        public void connect(){}
        public void disconnect(){}
        public boolean usingProxy(){return false;}
        public int getResponseCode(){
            assert !getInstanceFollowRedirects();
            assert ("Bearer "+TOKEN).equals(getRequestProperty("Authorization"));
            assert "identity".equals(getRequestProperty("Accept-Encoding"));
            if ("HEAD".equals(getRequestMethod()))return "revoked".equals(failure)?401:200;
            String[] parts=getRequestProperty("Range").substring(6).split("-");
            start=Long.parseLong(parts[0]);end=Long.parseLong(parts[1]);
            assert end-start<1024*1024;
            return "redirect".equals(failure)?302:206;
        }
        public String getContentType(){return "video/mp4";}
        public long getContentLengthLong(){return "HEAD".equals(getRequestMethod())?SIZE:end-start+1;}
        public String getHeaderField(String name){
            if ("ETag".equalsIgnoreCase(name))return "changed".equals(failure)&&!"HEAD".equals(getRequestMethod())?"\"bad\"":TAG;
            if ("Content-Range".equalsIgnoreCase(name))return "range".equals(failure)?"bytes 0-5/99":"bytes "+start+"-"+end+"/"+SIZE;
            return null;
        }
        public InputStream getInputStream(){
            int n=(int)(end-start+1);byte[] b=new byte["short".equals(failure)?n-1:n];
            for(int i=0;i<b.length;i++)b[i]=(byte)(start+i);
            return new ByteArrayInputStream(b);
        }
    }
    public static void main(String[] args)throws Exception{
        Connection c=new Connection("http://192.168.1.2:41732",TOKEN,TOKEN,TOKEN);
        AtomicBoolean active=new AtomicBoolean(true);
        int[] opens={0};
        try(VideoRangeSource r=new VideoRangeSource(c,"CLIP",active::get,url->{
            assert url.toString().equals(c.base+"/api/media/CLIP");opens[0]++;return new Fake(url,"");
        })){
            byte[] data=new byte[40];assert r.getSize()==SIZE;
            assert r.readAt(1024*1024-10,data,0,40)==40;
            for(int i=0;i<40;i++)assert data[i]==(byte)(1024*1024-10+i);
            assert opens[0]==3;
            assert r.readAt(1024*1024,data,0,10)==10&&opens[0]==3;
            assert r.readAt(SIZE-5,data,0,40)==5;
            assert r.readAt(SIZE,data,0,40)==-1;
            active.set(false);try{r.readAt(0,data,0,1);throw new AssertionError("revocation ignored");}catch(IOException expected){}
        }
        for(String failure:new String[]{"revoked","range","changed","redirect","short"}){
            try(VideoRangeSource r=new VideoRangeSource(c,"CLIP",()->true,url->new Fake(url,failure))){
                r.readAt(0,new byte[2],0,2);throw new AssertionError("accepted "+failure);
            }catch(IOException expected){}
        }
        active.set(true);
        try(VideoRangeSource r=new VideoRangeSource(c,"CLIP",active::get,url->new Fake(url,""),true)){
            assert r.readAt(SIZE-2,new byte[2],0,2)==2;
            active.set(false);
            try{r.readAt(SIZE-2,new byte[2],0,2);throw new AssertionError("playing stale data");}catch(IOException expected){}
        }
        for(String failure:new String[]{"revoked","range","changed","redirect","short"}){
            try(VideoRangeSource r=new VideoRangeSource(c,"CLIP",()->true,url->new Fake(url,failure),true)){
                r.readAt(0,new byte[2],0,2);throw new AssertionError("played "+failure);
            }catch(IOException expected){}
        }
        System.out.println("Video range transport: authenticated bounded reads, cache, seek, revocation and invalid response rejection: PASS");
    }
}
