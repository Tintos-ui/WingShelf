package de.eaglemobile.viewer;

import java.io.*;
import java.net.URI;
import java.nio.file.*;
import java.util.*;
import java.util.function.*;
import javax.net.ssl.HttpsURLConnection;

public final class VodLab {
    static final URI H=URI.create("https://media.example/test.m3u8"),D=H.resolve("test.mpd");
    static final HlsVod.Profile LONG=HlsVod.Profile.LONG_VOD;
    static Path dir,scratch;
    static final class Reply extends HttpsURLConnection {
        final Path path;
        Reply(URI u)throws IOException{
            super(u.toURL());
            String name=u.getPath().substring(1);
            if(!name.matches("[a-z0-9.-]+")||!u.getHost().equals(H.getHost()))throw new AssertionError();
            path=dir.resolve(name);
        }
        public int getResponseCode(){return 200;}
        public String getContentType(){return url.getPath().endsWith(".m3u8")?"application/vnd.apple.mpegurl":
                url.getPath().endsWith(".mpd")?"application/dash+xml":"application/octet-stream";}
        public long getContentLengthLong(){return path.toFile().length();}
        public String getHeaderField(String k){return null;}
        public InputStream getInputStream()throws IOException{return Files.newInputStream(path);}
        public String getCipherSuite(){throw new AssertionError();}
        public java.security.cert.Certificate[] getServerCertificates(){throw new AssertionError();}
        public java.security.cert.Certificate[] getLocalCertificates(){throw new AssertionError();}
        public void connect(){throw new AssertionError();}
        public void disconnect(){}
        public boolean usingProxy(){return false;}
    }
    static final HlsVod.Fetch LOCAL=(u,out,max,stop,progress)->
            HlsVod.copy(new Reply(u),HlsVod.playlist(u),out,max,stop,progress);
    interface Attempt {void go()throws Exception;}
    static void reject(Attempt a)throws Exception{
        try{a.go();throw new AssertionError("Unexpected acceptance");}catch(IOException expected){}
        assert scratch.toFile().list().length==0;
    }
    static File target()throws IOException{return Files.createTempFile(scratch,"preview-",".mp4").toFile();}
    static int write(OutputStream out,String value)throws IOException{
        byte[] bytes=value.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        out.write(bytes);return bytes.length;
    }
    static void bad(URI url,String text)throws Exception{
        int[] calls={0};
        reject(()->new VodBudget(target(),()->false,n->{},(u,o,m,s,p)->{
            assert ++calls[0]==1;return write(o,text);
        }).stage(url,null,(v,a,d,t,c)->{throw new AssertionError();}));
        assert calls[0]==1;
    }
    static final URI SPLIT=H.resolve("master.m3u8");
    static final String MASTER="#EXTM3U\n#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"aac\",NAME=\"Main\",DEFAULT=YES,AUTOSELECT=YES,URI=\"audio.m3u8\"\n"
            +HlsVodTest.quality+",AUDIO=\"aac\"\nclip.m3u8\n";
    static String playlist(int track,int count){
        StringBuilder b=new StringBuilder("#EXTM3U\n#EXT-X-VERSION:7\n#EXT-X-TARGETDURATION:5\n#EXT-X-MAP:URI=\"init-"+track+".mp4\"\n");
        for(int i=1;i<=count;i++)b.append("#EXTINF:5,\npart-").append(track).append("-").append(i).append(".m4s\n");
        return b.append("#EXT-X-ENDLIST\n").toString();
    }
    static void splitControls()throws Exception{
        int[] calls={0};
        CaptureSource.Preview menu=new VodBudget(target(),()->false,n->{},(u,o,m,s,p)->{
            assert ++calls[0]==1&&SPLIT.equals(u);return write(o,MASTER);
        }).stage(SPLIT,null,(v,a,d,t,c)->{throw new AssertionError();});
        assert menu.qualities.size()==1&&scratch.toFile().list().length==0;
        for(String audio:List.of(playlist(1,119),playlist(0,120),playlist(1,120).replace("part-1-1.","part-0-1."))){
            calls[0]=0;
            reject(()->new VodBudget(target(),()->false,n->{},(u,o,m,s,p)->{
                assert ++calls[0]<=2;return write(o,calls[0]==1?playlist(0,120):audio);
            }).stage(SPLIT,menu.qualities.get(0),(v,a,d,t,c)->{throw new AssertionError();}));
            assert calls[0]==2;
        }
        // Structurally valid chunks in a wrong sequence must fail even with a valid URL plan.
        Path wrong=dir.resolve("wrong.part");
        try(OutputStream out=Files.newOutputStream(wrong)){
            for(String name:List.of("init-0.mp4","part-0-1.m4s","part-0-3.m4s"))
                Files.copy(dir.resolve(name),out);
        }
        reject(()->ClearFragments.inspect(wrong.toFile(),true,10000,()->false));
        Files.delete(wrong);
        System.out.println("PASS master selection, cross-track identity, A/V duration mismatch, fragment sequence gap");
    }
    static void controls()throws Exception{
        String h=Files.readString(dir.resolve("test.m3u8")),d=Files.readString(dir.resolve("test.mpd"));
        reject(()->HlsVod.parse(H,h));
        reject(()->DashVod.parse(D,d));
        for(String x:List.of(h.replace("#EXT-X-ENDLIST",""),h.replace("s000.ts","s001.ts"),
              h.replace("s000.ts","https://other.example/a.ts"),h.replace("s000.ts","#EXT-X-KEY:METHOD=AES-128\ns000.ts"),
              h.replace("5.000000","16.000000"),h.replace("s000.ts","s000.ts?range=1-3")))bad(H,x);
        StringBuilder many=new StringBuilder("#EXTM3U\n");
        for(int i=0;i<=LONG.parts;i++)many.append("#EXTINF:1,\nx").append(i).append(".ts\n");
        bad(H,many+"#EXT-X-ENDLIST\n");
        for(String x:List.of(d.replace("static","dynamic"),d.replace("PT10M0.0S","PT31M"),
                d.replace("r=\"119\"","r=\"999999999\""),d.replace("r=\"119\"","r=\"118\""),
                d.replace("<Representation ","<ContentProtection/><Representation "),
                d.replace("part-","https://other.example/part-"),d.replace("init-$RepresentationID$","same")))bad(D,x);
        for(String mode:List.of("oversize","after-mux")){
            File f=target();
            String tiny="#EXTM3U\n#EXTINF:1,\na.ts\n#EXT-X-ENDLIST\n";
            long[] available={2L<<30};
            reject(()->new VodBudget(f,()->false,n->{},(u,o,m,s,p)->{
                if(u.equals(H))return write(o,tiny);
                o.write(new byte[188]);return 188;
            },()->available[0],System::nanoTime).stage(H,null,(v,a,ms,t,c)->{
                try(RandomAccessFile tmp=new RandomAccessFile(f,"rw")){
                    tmp.setLength(mode.equals("oversize")?ClearFragments.MAX_BYTES+1:4);
                }
                if(mode.equals("after-mux"))available[0]=0;
                return new CaptureSource.Preview("video/mp4",List.of());
            }));
        }
        final long[] free={0},now={0};
        for(String mode:List.of("preflight","full","cancel","deadline","declared","lying","mux")){
            free[0]=mode.equals("preflight")?0:2L<<30;
            now[0]=0;
            int[] calls={0},bytes={0};
            File file=target();
            HlsVod.Fetch fetch=(u,o,m,s,p)->{
                calls[0]++;
                if(calls[0]==2&&mode.equals("declared")){
                    HlsVodTest.Reply r;
                    try{r=new HlsVodTest.Reply(u);}catch(Exception e){throw new AssertionError(e);}
                    r.bytes=(long)m+1;
                    return HlsVod.copy(r,false,o,m,s,p);
                }
                int n=LOCAL.get(u,o,m,s,p);
                return calls[0]==2&&mode.equals("lying")?n+1:n;
            };
            VodBudget budget=new VodBudget(file,()->mode.equals("cancel")&&bytes[0]>0,n->{
                bytes[0]=n;
                if(mode.equals("full"))free[0]=0;
                if(mode.equals("deadline"))now[0]=LONG.timeout;
            },fetch,()->free[0],()->now[0]);
            reject(()->budget.stage(H,null,(video,audio,ms,required,stop)->{
                assert mode.equals("mux");Files.write(file.toPath(),new byte[]{1});
                free[0]=0;assert stop.getAsBoolean();throw new IOException("simulated mux abort");
            }));
            assert calls[0]==(mode.equals("preflight")?1:mode.equals("mux")?121:2);
        }
        System.out.println("PASS legacy limits, finite plans, duplicate identity, host, encryption, range, timeline, storage, abort, deadline, oversize, count mismatch, mux rollback");
    }
    static void inspectTS(File f,BooleanSupplier stop)throws IOException{
        try{
            Class<?> timing=Class.forName(StreamMux.class.getName()+"$Timing");
            var ctor=timing.getDeclaredConstructor();ctor.setAccessible(true);
            var inspect=StreamMux.class.getDeclaredMethod("inspect",File.class,BooleanSupplier.class,timing);
            inspect.setAccessible(true);
            Object t=ctor.newInstance();
            assert Boolean.TRUE.equals(inspect.invoke(null,f,stop,t));
            var offset=timing.getDeclaredMethod("offsetUs");offset.setAccessible(true);
            System.out.println("TS initial offset us "+offset.invoke(t));
        }catch(ReflectiveOperationException e){throw new IOException(e);}
    }
    static void stage(URI url)throws Exception{
        boolean split=url.equals(SPLIT),dash=url.equals(D)||split;
        File file=target();
        int[] last={0},calls={0},transferred={0};
        Set<URI> ids=new HashSet<>();
        HlsVod.Fetch fetch=(u,o,m,s,p)->{
            assert ids.add(u);
            calls[0]++;
            if(split&&calls[0]<=2){
                int track=calls[0]-1;
                assert u.equals(H.resolve(track==0?"clip.m3u8":"audio.m3u8"));
                return write(o,playlist(track,120));
            }
            int ord=calls[0]-(split?1:0);
            if(!u.equals(url)){
                assert m==LONG.bytes-transferred[0];
                String expected=dash?(ord<=122?"0":"1"):"";
                int index=ord-(dash&&ord>122?123:2);
                String name=dash?(index==0?"init-"+expected+".mp4":"part-"+expected+"-"+index+".m4s"):
                    String.format(Locale.ROOT,"s%03d.ts",index);
                assert u.equals(url.resolve(name)):u;
            }
            int n=LOCAL.get(u,o,m,s,p);
            if(!u.equals(url))transferred[0]+=n;
            return n;
        };
        VodBudget budget=new VodBudget(file,()->false,n->{assert n>last[0]&&n<=LONG.bytes;last[0]=n;},fetch);
        budget.stage(url,split?HlsVod.master(SPLIT,MASTER).choices.get(0):null,(v,a,ms,required,stop)->{
            assert ms==600000&&required==dash&&!stop.getAsBoolean();
            assert last[0]==v.length()+(a==null?0:a.length())&&last[0]>128L<<20;
            List<String> cmd=new ArrayList<>(List.of("ffmpeg","-nostdin","-v","error","-xerror","-y",
                    "-protocol_whitelist","file","-i",v.getAbsolutePath()));
            if(dash){
                int pictures=ClearFragments.inspect(v,true,ms,stop),sound=ClearFragments.inspect(a,false,ms,stop);
                assert pictures==7200&&sound>28000;
                System.out.println("fMP4 samples "+pictures+" / "+sound);
                try{ClearFragments.inspect(a,false,ms-1000,stop);throw new AssertionError();}catch(IOException expected){}
                cmd.addAll(List.of("-protocol_whitelist","file","-i",a.getAbsolutePath(),"-map","0:v","-map","1:a"));
            }else inspectTS(v,stop);
            cmd.addAll(List.of("-c","copy",file.getAbsolutePath()));
            Process child=new ProcessBuilder(cmd).inheritIO().start();
            try{
                if(!child.waitFor(60,java.util.concurrent.TimeUnit.SECONDS)||child.exitValue()!=0)throw new IOException();
            }catch(InterruptedException e){throw new InterruptedIOException();}
            finally{if(child.isAlive())child.destroyForcibly();}
            MediaFormats.verifyMovie(file);
            return new CaptureSource.Preview("video/mp4",List.of());
        });
        assert calls[0]==(split?244:dash?243:121)&&file.length()>(128L<<20);
        System.out.println(url.getPath()+" requests="+calls[0]+" input="+last[0]+" output="+file.length());
        Files.move(file.toPath(),dir.resolve(split?"split.mp4":dash?"dash.mp4":"hls.mp4"),StandardCopyOption.REPLACE_EXISTING);
        assert scratch.toFile().list().length==0;
    }
    public static void main(String[] args)throws Exception{
        dir=Path.of(args[0]);scratch=Files.createTempDirectory(dir,"stage-");
        try{controls();splitControls();stage(H);stage(D);stage(SPLIT);}finally{Files.delete(scratch);}
    }
}
