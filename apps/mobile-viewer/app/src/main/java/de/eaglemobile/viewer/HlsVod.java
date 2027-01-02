package de.eaglemobile.viewer;

import java.io.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import javax.net.ssl.HttpsURLConnection;

/** Small finite media playlists only. Validate the entire list before fetching any segment. */
final class HlsVod {
    private static final int MAX_LIST=65536;
    enum Profile {
        STANDARD(48,300,CaptureSource.MAX_BYTES,180),
        LONG_VOD(384,1800,240<<20,900);
        final int parts,seconds,bytes;
        final long timeout;
        Profile(int parts,int seconds,int bytes,int wallSeconds){
            this.parts=parts;this.seconds=seconds;this.bytes=bytes;
            timeout=wallSeconds*1_000_000_000L;
        }
    }
    private static final String LIMIT="Use one complete, unencrypted HLS video (AVC with optional AAC within the selected download limits). Live and protected streams are unsupported.";
    private static final int MAX_VARIANTS=12;
    private static final String MASTER_ERROR="Use a simple same-site HLS playlist with up to 12 AVC choices. Ambiguous audio, encryption and nested playlists are unsupported.";
    private static final String INFO="#EXT-X-STREAM-INF:";
    private static final java.util.regex.Pattern RANGE=java.util.regex.Pattern.compile(
            "(?i)(^|[;&])(range|bytestart|byteend)(=|[;&]|$)");
    private static final java.util.regex.Pattern ATTRIBUTE=java.util.regex.Pattern.compile(
            "([A-Z-]{1,32})=(\"[^\"\\r\\n]{1,4096}\"|[^,\"\\s]{1,40})(,|$)");
    final List<Variant> choices=new ArrayList<>();

    private static Map<String,String> attributes(String metadata)throws CaptureSource.Problem{
        if(metadata.endsWith(","))throw new CaptureSource.Problem(MASTER_ERROR);
        Map<String,String> fields=new HashMap<>();
        java.util.regex.Matcher m=ATTRIBUTE.matcher(metadata);
        int offset=0;
        while(offset<metadata.length()){
            if(!m.region(offset,metadata.length()).lookingAt()||fields.put(m.group(1),m.group(2))!=null)
                throw new CaptureSource.Problem(MASTER_ERROR);
            offset=m.end();
        }
        return fields;
    }

    private static URI resource(URI page,String raw)throws CaptureSource.Problem{
        try{
            if(raw==null||raw.contains("#"))throw new CaptureSource.Problem(LIMIT);
            URI child=CaptureSource.checked(page.resolve(raw).toASCIIString());
            if(!child.getHost().equalsIgnoreCase(page.getHost())||ranged(child)
                    ||child.normalize().getPath().equals(page.normalize().getPath()))throw new CaptureSource.Problem(LIMIT);
            return child;
        }catch(IllegalArgumentException invalid){throw new CaptureSource.Problem(LIMIT);}
    }

    private static String quoted(String value)throws CaptureSource.Problem{
        if(value==null||!value.startsWith("\"")||!value.endsWith("\""))throw new CaptureSource.Problem(MASTER_ERROR);
        return value.substring(1,value.length()-1);
    }

    private static final class Audio {
        final URI link;
        final String name,language;
        final boolean primary;
        Audio(URI page,String metadata,Map<String,List<Audio>> groups,Set<URI> links)throws CaptureSource.Problem{
            Map<String,String> fields=attributes(metadata);
            if(!"AUDIO".equals(fields.remove("TYPE")))throw new CaptureSource.Problem(MASTER_ERROR);
            String id=quoted(fields.remove("GROUP-ID"));
            name=quoted(fields.remove("NAME"));
            link=resource(page,quoted(fields.remove("URI")));
            language=fields.containsKey("LANGUAGE")?quoted(fields.remove("LANGUAGE")):"";
            if(!language.isEmpty()&&!language.matches("[A-Za-z]{2,3}(-[A-Za-z0-9]{2,8}){0,2}"))
                throw new CaptureSource.Problem(MASTER_ERROR);
            if(fields.containsKey("CHANNELS"))quoted(fields.remove("CHANNELS"));
            primary="YES".equals(fields.get("DEFAULT"));
            if(primary&&"NO".equals(fields.get("AUTOSELECT")))throw new CaptureSource.Problem(MASTER_ERROR);
            for(String key:new String[]{"DEFAULT","AUTOSELECT"})
                if(fields.containsKey(key)&&!fields.remove(key).matches("YES|NO"))throw new CaptureSource.Problem(MASTER_ERROR);
            if(!fields.isEmpty()||!playlist(link)||links.size()>=MAX_VARIANTS||!links.add(link))
                throw new CaptureSource.Problem(MASTER_ERROR);
            List<Audio> options=groups.computeIfAbsent(id,key->new ArrayList<>());
            // Never show raw names or URLs. Multiple tracks need distinct language labels.
            for(Audio other:options)
                if(language.isEmpty()||other.language.isEmpty()||language.equalsIgnoreCase(other.language)
                        ||name.equalsIgnoreCase(other.name)||primary&&other.primary)
                    throw new CaptureSource.Problem(MASTER_ERROR);
            options.add(this);
        }
    }

    static final class Variant {
        final URI master,link,audioLink;
        final String label;
        final boolean audio;
        private Variant(URI parent,URI child,Map<String,String> metadata,Audio track)throws CaptureSource.Problem{
            master=parent;
            link=child;
            Map<String,String> fields=new HashMap<>(metadata);
            audioLink=track==null?null:track.link;
            String bandwidth=fields.remove("BANDWIDTH");
            String resolution=fields.remove("RESOLUTION");
            String codecs=fields.remove("CODECS");
            if(bandwidth==null||!bandwidth.matches("[1-9][0-9]{0,9}")
                    ||(resolution!=null&&!resolution.matches("[1-9][0-9]{0,4}x[1-9][0-9]{0,4}"))
                    ||!fields.getOrDefault("FRAME-RATE","1").matches("[1-9][0-9]{0,2}(\\.[0-9]{1,3})?")
                    ||!fields.getOrDefault("AVERAGE-BANDWIDTH","1").matches("[1-9][0-9]{0,9}")
                    ||!"NONE".equals(fields.getOrDefault("CLOSED-CAPTIONS","NONE"))
                    ||!"SDR".equals(fields.getOrDefault("VIDEO-RANGE","SDR")))
                throw new CaptureSource.Problem(MASTER_ERROR);
            fields.keySet().removeAll(Arrays.asList("FRAME-RATE","AVERAGE-BANDWIDTH","CLOSED-CAPTIONS","VIDEO-RANGE"));
            if(!fields.isEmpty())throw new CaptureSource.Problem(MASTER_ERROR);
            if(codecs!=null&&!codecs.matches("(?i)\"(avc1\\.[a-f0-9]{6}(, *mp4a\\.40\\.2)?|mp4a\\.40\\.2, *avc1\\.[a-f0-9]{6})\""))
                throw new CaptureSource.Problem(MASTER_ERROR);
            audio=codecs!=null&&codecs.toLowerCase(Locale.ROOT).contains("mp4a.");
            if(audioLink!=null&&!audio)throw new CaptureSource.Problem(MASTER_ERROR);
            label="Advertised · "+(resolution==null?"Size not declared":resolution.replace("x"," × "))
                    +" · "+bandwidth+" bit/s\n"+(codecs==null?"Codecs not declared":
                    codecs.substring(1,codecs.length()-1)+(track!=null?" · Separate AAC"+(track.language.isEmpty()?"":" · "+track.language):audio?" · AAC":" · No audio advertised"));
        }
    }

    static boolean ranged(URI uri){
        String query=uri.getQuery();
        return query!=null&&RANGE.matcher(query).find();
    }

    // Parse every declaration before presenting any choice. A child must be a
    // finite media playlist. No automatic fallback, nested master or second origin.
    static HlsVod master(URI page,String text)throws CaptureSource.Problem{
        HlsVod plan=new HlsVod();
        String[] lines=text.split("\\r?\\n");
        if(text.length()>MAX_LIST||lines.length==0||!"#EXTM3U".equals(lines[0]))
            throw new CaptureSource.Problem(MASTER_ERROR);
        Map<String,List<Audio>> groups=new HashMap<>();
        Set<URI> tracks=new HashSet<>();
        String media="#EXT-X-MEDIA:";
        for(String line:lines)if(line.startsWith(media)){
            if(line.length()>4096)throw new CaptureSource.Problem(MASTER_ERROR);
            new Audio(page,line.substring(media.length()),groups,tracks);
        }
        Set<URI> links=new HashSet<>();
        String pending=null;
        for(int i=1;i<lines.length;i++){
            String row=lines[i];
            if(row.length()>4096)throw new CaptureSource.Problem(MASTER_ERROR);
            if(row.isEmpty()||row.startsWith("#")&&!row.startsWith("#EXT"))continue;
            if(pending==null){
                if(row.startsWith(media))continue;
                if(row.matches("#EXT-X-(VERSION:[0-9]+|INDEPENDENT-SEGMENTS)"))continue;
                if(!row.startsWith(INFO)||links.size()>=MAX_VARIANTS)throw new CaptureSource.Problem(MASTER_ERROR);
                pending=row.substring(INFO.length());
            }else{
                URI child=resource(page,row);
                if(!playlist(child)||tracks.contains(child)||!links.add(child))throw new CaptureSource.Problem(MASTER_ERROR);
                Map<String,String> fields=attributes(pending);
                String group=fields.remove("AUDIO");
                List<Audio> options=group==null?Collections.singletonList(null):groups.get(quoted(group));
                if(options==null||plan.choices.size()+options.size()>MAX_VARIANTS)
                    throw new CaptureSource.Problem(MASTER_ERROR);
                for(Audio option:options)plan.choices.add(new Variant(page,child,fields,option));
                pending=null;
            }
        }
        for(Variant variant:plan.choices)tracks.remove(variant.audioLink);
        if(!tracks.isEmpty()||pending!=null||links.isEmpty())throw new CaptureSource.Problem(MASTER_ERROR);
        return plan;
    }

    final List<URI> parts=new ArrayList<>();
    long milliseconds;

    static boolean playlist(URI uri){
        return uri.getPath().toLowerCase(Locale.ROOT).endsWith(".m3u8")&&!ranged(uri);
    }

    static HlsVod parse(URI page,String text)throws CaptureSource.Problem {
        return parse(page,text,false,Profile.STANDARD);
    }

    private static HlsVod parse(URI page,String text,boolean fragmented,Profile profile)throws CaptureSource.Problem{
        HlsVod plan=new HlsVod();
        boolean pending=false,ended=false;
        double duration=0;
        String[] lines=text.split("\\r?\\n");
        if(lines.length==0||!lines[0].equals("#EXTM3U"))throw new CaptureSource.Problem(LIMIT);
        for(int i=1;i<lines.length;i++){
            String row=lines[i].trim();
            if(row.isEmpty())continue;
            if(ended||row.length()>4096)throw new CaptureSource.Problem(LIMIT);
            if(row.equals("#EXT-X-ENDLIST")){ended=true;continue;}
            if(fragmented&&row.startsWith("#EXT-X-MAP:")){
                Map<String,String> fields=attributes(row.substring("#EXT-X-MAP:".length()));
                URI init=resource(page,quoted(fields.remove("URI")));
                if(!fields.isEmpty()||pending||!plan.parts.isEmpty()||!init.getPath().toLowerCase(Locale.ROOT).endsWith(".mp4"))
                    throw new CaptureSource.Problem(LIMIT);
                plan.parts.add(init);
            }else if(row.startsWith("#EXTINF:")){
                if(fragmented&&plan.parts.isEmpty())throw new CaptureSource.Problem(LIMIT);
                if(pending||!row.matches("#EXTINF:[0-9]{1,3}(\\.[0-9]{1,9})?,.*"))throw new CaptureSource.Problem(LIMIT);
                double seconds=Double.parseDouble(row.substring(8,row.indexOf(',')));
                duration+=seconds;
                if(seconds<=0||seconds>300||duration>profile.seconds)throw new CaptureSource.Problem(LIMIT);
                pending=true;
            }else if(row.startsWith("#")){
                if(row.startsWith("#EXT")&&!row.matches("#EXT-X-((VERSION|TARGETDURATION|MEDIA-SEQUENCE):[0-9]+|PLAYLIST-TYPE:VOD|INDEPENDENT-SEGMENTS)"))
                    throw new CaptureSource.Problem(LIMIT);
            }else{
                if(!pending||plan.parts.size()>=profile.parts||row.contains("#"))throw new CaptureSource.Problem(LIMIT);
                URI part=resource(page,row);
                if(!part.getPath().toLowerCase(Locale.ROOT).endsWith(fragmented?".m4s":".ts")||plan.parts.contains(part))
                    throw new CaptureSource.Problem(LIMIT);
                plan.parts.add(part);
                pending=false;
            }
        }
        plan.milliseconds=Math.round(duration*1000);
        if(!ended||pending||plan.parts.isEmpty()||plan.milliseconds<1)throw new CaptureSource.Problem(LIMIT);
        return plan;
    }

    interface Fetch {
        int get(URI uri,OutputStream out,int max,BooleanSupplier stop,IntConsumer progress)throws IOException;
    }
    static long pull(URI page,File transport,BooleanSupplier cancel,IntConsumer progress,Fetch fetch)throws IOException{
        HlsVod result=pull(page,transport,cancel,progress,fetch,null);
        if(!result.choices.isEmpty())throw new CaptureSource.Problem("Select a video first.");
        return result.milliseconds;
    }
    static HlsVod pull(URI page,File transport,BooleanSupplier cancel,IntConsumer progress,Fetch fetch,
                       Variant selected)throws IOException{
        return pull(page,transport,cancel,progress,fetch,selected,null);
    }
    static HlsVod pull(URI page,File transport,BooleanSupplier cancel,IntConsumer progress,Fetch fetch,
                       Variant selected,File audio)throws IOException{
        return pull(page,transport,cancel,progress,fetch,selected,audio,Profile.STANDARD);
    }
    static HlsVod pull(URI page,File transport,BooleanSupplier cancel,IntConsumer progress,Fetch fetch,
                       Variant selected,File audio,Profile profile)throws IOException{
        boolean split=selected!=null&&selected.audioLink!=null;
        if(split&&(audio==null||audio.getCanonicalFile().equals(transport.getCanonicalFile())))
            throw new CaptureSource.Problem(MASTER_ERROR);
        if(!playlist(CaptureSource.checked(page.toASCIIString())))throw new CaptureSource.Problem(LIMIT);
        if(selected!=null){
            if(!selected.master.equals(page))throw new CaptureSource.Problem(MASTER_ERROR);
            page=selected.link;
        }
        long start=System.nanoTime();
        BooleanSupplier stop=()->cancel.getAsBoolean()||System.nanoTime()-start>profile.timeout;
        String text=index(page,stop,fetch);
        if(text.contains("\n"+INFO)){
            if(selected!=null)throw new CaptureSource.Problem(MASTER_ERROR);
            return master(page,text);
        }
        HlsVod plan=parse(page,text,split,profile);
        if(split){
            URI sound=selected.audioLink;
            HlsVod track=parse(sound,index(sound,stop,fetch),true,profile);
            if(plan.parts.size()+track.parts.size()>profile.parts+2||!Collections.disjoint(plan.parts,track.parts)
                    ||Math.abs(plan.milliseconds-track.milliseconds)>150)
                throw new CaptureSource.Problem("The separate audio and video playlists do not match or exceed the combined part budget.");
            int total=download(plan,transport,stop,progress,fetch,true,0,profile);
            download(track,audio,stop,progress,fetch,true,total,profile);
        }else download(plan,transport,stop,progress,fetch,false,0,profile);
        return plan;
    }

    private static String index(URI page,BooleanSupplier stop,Fetch fetch)throws IOException{
        if(stop.getAsBoolean())throw new InterruptedIOException();
        ByteArrayOutputStream list=new ByteArrayOutputStream();
        fetch.get(page,list,MAX_LIST,stop,n->{});
        if(stop.getAsBoolean())throw new InterruptedIOException();
        if(list.size()>MAX_LIST)throw new CaptureSource.Problem(LIMIT);
        return StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(list.toByteArray())).toString();
    }

    private static int download(HlsVod plan,File transport,BooleanSupplier stop,IntConsumer progress,
                                Fetch fetch,boolean fragmented,int total,Profile profile)throws IOException{
        try(OutputStream out=new BufferedOutputStream(new FileOutputStream(transport))){
            for(URI part:plan.parts){
                if(stop.getAsBoolean())throw new InterruptedIOException();
                if(total>=profile.bytes)throw new CaptureSource.Problem(LIMIT);
                final int offset=total;
                int size=fetch.get(part,out,profile.bytes-total,stop,n->progress.accept(offset+n));
                if(size<=0||(!fragmented&&size%188!=0)||size>profile.bytes-total)throw new CaptureSource.Problem(LIMIT);
                total+=size;
            }
        }
        if(stop.getAsBoolean())throw new InterruptedIOException();
        return total;
    }

    static int copy(HttpsURLConnection c,boolean playlist,OutputStream out,int max,BooleanSupplier stop,IntConsumer progress)throws IOException{
        int status=c.getResponseCode();
        if(status==401||status==403)
            throw new CaptureSource.Problem("Access refused (HTTP "+status+"). WingShelf does not use browser logins.");
        if(status!=200||c.getHeaderField("Content-Range")!=null)
            throw new CaptureSource.Problem("The playlist or a part was unavailable. Redirects and partial segments are unsupported.");
        String type=String.valueOf(c.getContentType()).split(";",2)[0].trim().toLowerCase(Locale.ROOT);
        boolean fragment=c.getURL().getPath().toLowerCase(Locale.ROOT).matches(".*\\.(mp4|m4s)");
        boolean dash=DashVod.manifest(URI.create(c.getURL().toString()));
        if(dash){
            if(!type.equals("application/dash+xml")&&!type.equals("application/octet-stream"))
                throw new CaptureSource.Problem("Expected a DASH manifest. The server returned a different type.");
        }else if(!(playlist?type.matches("application/(vnd\\.apple\\.mpegurl|x-mpegurl)|audio/(x-)?mpegurl"):
                type.equals("application/octet-stream")||(fragment?type.matches("(audio|video)/mp4|(audio|video|application)/iso[.-]segment"):type.equals("video/mp2t"))))throw new CaptureSource.Problem(LIMIT);
        long expected=c.getContentLengthLong();
        if(expected>max)throw new CaptureSource.Problem(LIMIT);
        byte[] buf=new byte[32768];
        int total=0,last=0;
        try(InputStream in=new BufferedInputStream(c.getInputStream())){
            while(true){
                if(stop.getAsBoolean())throw new InterruptedIOException();
                int n=in.read(buf);
                if(n<0)break;
                if(n==0||n>max-total)throw new CaptureSource.Problem(LIMIT);
                out.write(buf,0,n);
                total+=n;
                if(total-last>=524288){progress.accept(total);last=total;}
            }
        }
        if(expected>=0&&total!=expected)throw new CaptureSource.Problem("Incomplete download. Try again.");
        progress.accept(total);
        return total;
    }
}
