package de.eaglemobile.viewer;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.LongSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.HttpsURLConnection;

/**
 * One explicit HTTPS request per preview. A page is treated only as text.
 * Redirect and media targets are returned as choices, never fetched implicitly.
 */
final class CaptureSource {
    static final int MAX_BYTES=128*1024*1024,MAX_PAGE=512*1024,MAX_CHOICES=24;
    private static final Pattern TEXT=Pattern.compile("(?i)https://[^\\s<>\"\\p{Cntrl}]+");
    private static final Pattern START=Pattern.compile("(?i)<!--|<([a-z][^<\\s/>]*)(?=[\\s/>])");
    // Consume each complete attribute, including irrelevant quoted text.
    private static final Pattern ATTRIBUTE=Pattern.compile(
            "\\G\\s*([^\\s=\"'<>/]+)(?:\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s\"'<>]+)))?");
    private volatile HttpsURLConnection active;
    static final class Problem extends IOException { Problem(String text){super(text);} }
    static String shared(String input){
        if(input==null||input.length()>16384)return "";
        Matcher m=TEXT.matcher(input.replaceAll("(?i)(?:blob|data):[^\\s<>]+"," "));
        if(!m.find())return "";
        String link=m.group();
        return link.length()<=4096?link:"";
    }
    static URI checked(String input)throws Problem{
        if(input!=null&&input.length()<=4096)try{
            String address=input.trim();
            for(int i=0;i<address.length();i++){
                char c=address.charAt(i);
                if(Character.isWhitespace(c)||Character.isSpaceChar(c))
                    throw new Problem("Remove the space or line break at position "+(i+1)+" in the link.");
                if(Character.getType(c)==Character.FORMAT||Character.isISOControl(c))
                    throw new Problem("Remove the invisible character at position "+(i+1)+" in the link.");
            }
            URI uri=new URI(address);
            String h=uri.getHost();
            if(h==null)throw new URISyntaxException("","Missing host");
            h=h.toLowerCase(Locale.ROOT);
            if("https".equalsIgnoreCase(uri.getScheme())&&uri.getRawUserInfo()==null
                    &&(uri.getPort()==-1||uri.getPort()==443)
                    &&h.length()<=253&&h.matches("[a-z0-9.-]+\\.[a-z][a-z0-9-]*")
                    &&!h.matches(".*\\.(localhost|local|internal|home|lan|arpa|onion|invalid)")
                    &&!uri.toASCIIString().matches("(?i).*%(0a|0d|00).*")){
                String s=uri.toASCIIString();
                if(s.length()<=4096)return URI.create(s.split("#",2)[0]);
            }
        }catch(URISyntaxException|IllegalArgumentException ignored){}
        throw new Problem("Enter a public HTTPS link without credentials or a custom port.");
    }
    static String publicSource(URI uri){return uri.toASCIIString().split("[?#]",2)[0];}
    static final int LIST_LIMIT=16384;
    static boolean multiple(String input){
        if(input==null||input.length()>LIST_LIMIT)return false;
        Matcher urls=Pattern.compile("(?i)(?:^|[\\s•·])https?://").matcher(input);
        return urls.find()&&urls.find();
    }
    static List<Item> lines(String text,String tags)throws Problem{
        if(text==null||text.length()>LIST_LIMIT)throw new Problem("Use up to 16,384 characters.");
        List<Item> items=new ArrayList<>();
        Set<String> seen=new HashSet<>();
        int n=0;
        for(String raw:text.split("\\r\\n|[\\r\\n]")){
            n++;
            String value=raw.trim();
            if(value.isEmpty())continue;
            if(items.size()>=12)throw new Problem("Use up to 12 links at a time.");
            String url;
            try{url=checked(value).toASCIIString();}
            catch(Problem e){throw new Problem("Line "+n+" needs one public HTTPS link.");}
            if(!seen.add(url))throw new Problem("Remove the repeated link on line "+n+".");
            items.add(new Item(url,"","","",tags));
        }
        if(items.isEmpty())throw new Problem("Enter at least one public HTTPS link.");
        return items;
    }
    /** Only original, explicitly skipped candidates in this review. No bytes or saved items. */
    static final class Deferred {
        private final List<Item> skipped=new ArrayList<>();
        int size(){return skipped.size();}
        void add(Item item){
            if(skipped.size()>=12||skipped.contains(item))throw new IllegalStateException("Invalid capture queue");
            skipped.add(item);
        }
        List<Item> resume(List<Item> items,int current){
            if(skipped.isEmpty()||current<0||current>=items.size()||skipped.size()+items.size()-current>12)
                throw new IllegalStateException("Invalid capture queue");
            List<Item> remaining=new ArrayList<>(skipped);
            remaining.addAll(items.subList(current,items.size()));
            skipped.clear();
            return remaining;
        }
    }
    static final class Item {
        final String url,source,title,description,tags;
        Item(String url,String source,String title,String description){
            this(url,source,title,description,"");
        }
        Item(String url,String source,String title,String description,String tags){
            this.url=url;this.source=source;this.title=title;this.description=description;this.tags=tags;
        }
    }
    static List<Item> selection(List<String> urls,List<String> titles,String source,String description)throws Problem{
        return selection(urls,titles,source,description,"");
    }
    private static List<Item> selection(List<String> urls,List<String> titles,String source,String description,String tags)throws Problem{
        if(urls.isEmpty()||urls.size()>12||(!titles.isEmpty()&&titles.size()!=urls.size()))
            throw new Problem("Invalid capture selection.");
        String page=source==null?"":publicSource(checked(source));
        List<Item> items=new ArrayList<>();
        Set<String> seen=new HashSet<>();
        for(int i=0;i<urls.size();i++){
            String link=checked(urls.get(i)).toASCIIString();
            if(!seen.add(link))throw new Problem("Repeated capture link.");
            items.add(new Item(link,page,titles.isEmpty()?"":titles.get(i),description==null?"":description,tags));
        }
        return items;
    }
    static boolean external(InetAddress address){
        if(address.isAnyLocalAddress()||address.isLoopbackAddress()||address.isLinkLocalAddress()
                ||address.isSiteLocalAddress()||address.isMulticastAddress())return false;
        byte[] raw=address.getAddress();
        if(raw.length==16){
            // Global unicast only. Exclude documentation and transition ranges.
            return (raw[0]&0xe0)==0x20
                &&!(raw[0]==0x20&&raw[1]==2)
                &&!(raw[0]==0x20&&raw[1]==1&&((raw[2]==13&&(raw[3]&255)==184)||(raw[2]==0&&raw[3]==0)));
        }
        int a=raw[0]&255,b=raw[1]&255,c=raw[2]&255;
        return a>0&&a<224&&!(a==100&&b>=64&&b<=127)
                &&!(a==192&&b==0&&(c==0||c==2))&&!(a==198&&(b==18||b==19||(b==51&&c==100)))
                &&!(a==203&&b==0&&c==113);
    }
    static List<URI> candidates(URI page,String text){
        return inspect(page,text,"text/html").links;
    }
    // A quoted comparison is ordinary text. Stop on incomplete markup rather
    // than treating a later substring of a quoted value as a fresh tag.
    private static int tagEnd(String text,int offset){
        char quote=0;
        for(int i=offset;i<text.length();i++){
            char ch=text.charAt(i);
            if(quote!=0){
                if(ch==quote)quote=0;
            }else if(ch=='"'||ch=='\'')quote=ch;
            else if(ch=='>')return i;
        }
        return -1;
    }
    private static final String STREAM_HELP="This looks like a stream or partial file. Share a complete public video link or import a permitted file from Files.";
    private static final Pattern PARTIAL=Pattern.compile(
            "(?i)(^|&)((bytestart|byteend)=[0-9]+|range=(bytes=)?[0-9]+-[0-9]*)(?:&|$)");
    private static boolean stream(URI uri){
        String path=uri.getPath().toLowerCase(Locale.ROOT);
        if(path.matches(".*\\.(m3u8?|mpd|m4s|cmfv|cmfa|ts)"))return true;
        return partial(uri);
    }
    static boolean partial(URI uri){
        String query=uri.getRawQuery();
        return query!=null&&PARTIAL.matcher(query).find();
    }
    private static boolean videoFile(URI uri){
        String path=uri.getPath();
        try{return MediaFormats.mime(path.substring(path.lastIndexOf('.')+1).toLowerCase(Locale.ROOT)).startsWith("video/");}
        catch(IOException ignored){return false;}
    }
    // Reserve a few slots for video even when a page starts with a large image gallery.
    private static final class Choices {
        final LinkedHashSet<URI> links=new LinkedHashSet<>();
        final Set<URI> videos=new HashSet<>(),posters=new HashSet<>();
        boolean embedded,videoOnly;
        void offer(URI page,String raw,boolean anchor,boolean video,boolean poster){
            if(raw==null||raw.trim().isEmpty()||raw.length()>4096)return;
            String value=raw.trim();
            if(value.regionMatches(true,0,"blob:",0,5)){if(!anchor)embedded=true;return;}
            try{
                URI candidate=checked(page.resolve(value).toASCIIString());
                if(page.equals(candidate))return;
                boolean playlist=videoOnly&&!poster&&(HlsVod.playlist(candidate)||DashVod.manifest(candidate));
                if(stream(candidate)&&!playlist){embedded=true;return;}
                boolean file=videoFile(candidate)||playlist;
                if(videoOnly&&(poster||(!video&&!file)))return;
                if(anchor&&!file)return;
                boolean movie=!poster&&(video||file);
                if(!links.contains(candidate)&&links.size()==MAX_CHOICES){
                    if(!movie||videos.size()>=6)return;
                    URI replace=null;
                    for(URI old:links)if(!videos.contains(old))replace=old;
                    if(replace==null)return;
                    links.remove(replace);
                    posters.remove(replace);
                }
                links.add(candidate);
                if(movie)videos.add(candidate);
                if(poster)posters.add(candidate);
            }catch(IllegalArgumentException|Problem ignored){}
        }
    }
    private static Preview inspect(URI page,String text,String mime){
        return inspect(page,text,mime,false);
    }
    static Preview videoPage(URI page,String text){
        return inspect(page,text,"text/html",true);
    }
    // Read one inert MDN interactive example. No general entity decoding, script
    // evaluation, external origins or fallback from a malformed example.
    private static String exampleMp4(String html){
        if(html.length()>65536||html.getBytes(StandardCharsets.UTF_8).length>65536)return null;
        String marker="id=\"html-editor\"";
        int start=html.indexOf(marker);
        if(start<0||start!=html.lastIndexOf(marker))return null;
        int end=html.indexOf("</div>",start);
        if(end<0)return null;
        String block=html.substring(start,end);
        int first=block.indexOf("<pre><code>"),last=block.indexOf("</code></pre>");
        if(first<0||first!=block.lastIndexOf("<pre><code>")||last!=block.lastIndexOf("</code></pre>")
                ||last<first+11||last-first>4107)return null;
        String sample=block.substring(first+11,last).trim();
        if(sample.contains("<")||sample.replace("&lt;","").contains("&"))return null;
        String[] tokens=sample.split("&lt;",-1);
        if(tokens.length<4||!tokens[0].isEmpty()||!tokens[1].trim().matches("video(?: +(?:controls|(?:width|height)=\"[0-9]{1,5}\")){0,3}>")
                ||!tokens[tokens.length-1].equals("/video>"))return null;
        Pattern src=Pattern.compile("source +src=\"(/media/cc0-videos/[A-Za-z0-9_-]{1,80})[.](webm|mp4)\" +type=\"video/\\2\" */?>");
        Set<String> paths=new HashSet<>();
        String base=null,mp4=null;
        boolean inLink=false;
        for(int i=2;i<tokens.length-1;i++){
            String token=tokens[i];
            int close=token.indexOf('>');
            if(close<0)return null;
            String tag=token.substring(0,close+1);
            Matcher m=src.matcher(tag);
            if(inLink){
                if(!tag.equals("/a>"))return null;
                inLink=false;
            }else if(m.matches()){
                if(base!=null&&!base.equals(m.group(1)))return null;
                base=m.group(1);
                String path=base+"."+m.group(2);
                if(!paths.add(path))return null;
                if(m.group(2).equals("mp4"))mp4=path;
            }else if(tag.startsWith("a href=\"")&&tag.endsWith("\">")&&tag.length()>10
                    &&paths.contains(tag.substring(8,tag.length()-2)))inLink=true;
            else return null;
        }
        return inLink?null:mp4;
    }
    private static Preview inspect(URI page,String text,String mime,boolean videoOnly){
        String title="",description="";
        Choices choices=new Choices();
        choices.videoOnly=videoOnly;
        Set<URI> links=choices.links;
        Map<URI,String> variants=new LinkedHashMap<>();
        if(videoOnly&&"interactive-examples.mdn.mozilla.net".equalsIgnoreCase(page.getHost())
                &&page.getRawPath().startsWith("/pages/tabbed/")){
            if(page.toASCIIString().matches("https://interactive-examples[.]mdn[.]mozilla[.]net/pages/tabbed/[A-Za-z0-9_-]{1,80}[.]html"))
                choices.offer(page,exampleMp4(text),false,true,false);
            text="";
        }
        if(text.length()>MAX_PAGE)text=text.substring(0,MAX_PAGE);
        Matcher tag=START.matcher(text);
        int start=0,visited=0,remaining=256,scanned=0,anchors=0;
        while(visited<1500&&scanned++<15000&&tag.find(start)){
            if(tag.group(1)==null){
                int close=text.indexOf("-->",tag.end());
                if(close<0)break;
                start=close+3;
                continue;
            }
            int end=tagEnd(text,tag.end());
            if(end<0)break;
            start=end+1;
            String type=tag.group(1).toLowerCase(Locale.ROOT);
            if(type.equals("script")||type.equals("style")||type.equals("textarea")||type.equals("title")){
                Matcher close=Pattern.compile("(?i)</"+type+"\\s*>").matcher(text);
                if(!close.find(start))break;
                start=close.end();
                continue;
            }
            if(!type.equals("img")&&!type.equals("video")&&!type.equals("source")&&!type.equals("meta")&&!type.equals("a"))continue;
            if(type.equals("a")){
                if(++anchors>1500)continue;
            }else visited++;
            if(end-tag.end()>8192)continue;
            Matcher attr=ATTRIBUTE.matcher(text.substring(tag.end(),end));
            Map<String,String> attrs=new HashMap<>();
            while(attr.find()){
                String val=attr.group(2)!=null?attr.group(2):attr.group(3)!=null?attr.group(3):attr.group(4);
                if(val!=null)attrs.putIfAbsent(attr.group(1).toLowerCase(Locale.ROOT),val.replace("&amp;","&").replace("&#38;","&"));
            }
            if(type.equals("img")||type.equals("source"))remaining=responsive(page,attrs.get("srcset"),variants,remaining);
            if(type.equals("a")){
                choices.offer(page,attrs.get("href"),true,false,false);
            }else if(type.equals("meta")){
                String role=attrs.getOrDefault("property",attrs.getOrDefault("name",""));
                String value=attrs.getOrDefault("content","").trim();
                if(title.isEmpty()&&role.matches("(?i)(og|twitter):title")&&value.length()<=240)title=value;
                if(description.isEmpty()&&role.matches("(?i)((og|twitter):)?description")&&value.length()<=500)description=value;
                if(role.matches("(?i)(og|twitter):image(:(url|src|secure_url))?"))
                    choices.offer(page,value,false,false,false);
                if(role.matches("(?i)((og|twitter):video(:(url|src|secure_url))?|twitter:player:stream)"))
                    choices.offer(page,value,false,true,false);
            }else{
                boolean video=type.equals("video");
                choices.offer(page,attrs.get("src"),false,video||attrs.getOrDefault("type","").startsWith("video/"),false);
                if(video)choices.offer(page,attrs.get("poster"),false,false,true);
            }
        }
        if(!videoOnly)for(URI variant:variants.keySet()){
            if(links.size()==MAX_CHOICES)break;
            links.add(variant);
        }
        Preview result=new Preview(mime,new ArrayList<>(links),title,description,publicSource(page),variants);
        result.videos.addAll(choices.videos);
        result.posters.addAll(choices.posters);
        result.embedded=choices.embedded;
        return result;
    }
    // URL tokens can contain commas, notably in paths and inline data. Never split
    // an untrusted token into a new relative URL at an embedded comma.
    private static int responsive(URI page,String set,Map<URI,String> variants,int remaining){
        if(set==null)return remaining;
        int n=set.length(),i=0;
        for(int count=0;count<64&&i<n&&remaining>0&&variants.size()<MAX_CHOICES;count++){
            remaining--;
            while(i<n&&(space(set.charAt(i))||set.charAt(i)==','))i++;
            int start=i;
            while(i<n&&!space(set.charAt(i)))i++;
            String raw=set.substring(start,i),hint="";
            if(raw.endsWith(","))raw=raw.substring(0,raw.length()-1);
            else{
                int desc=i;
                while(i<n&&set.charAt(i)!=',')i++;
                hint=set.substring(desc,i).trim();
                if(!hint.isEmpty()&&!hint.matches("[1-9][0-9]{0,5}w")){
                    if(!hint.matches("[0-9]{1,3}(?:\\.[0-9]{1,3})?x")||
                            Double.parseDouble(hint.substring(0,hint.length()-1))<=0)continue;
                }
            }
            if(raw.isEmpty()||raw.length()>4096||raw.endsWith(","))continue;
            try{
                URI candidate=checked(page.resolve(raw).toASCIIString());
                if(!candidate.equals(page)&&!stream(candidate))variants.putIfAbsent(candidate,hint);
            }catch(IllegalArgumentException|Problem ignored){}
        }
        return remaining;
    }
    private static boolean space(char c){
        return c==' '||c=='\n'||c=='\r'||c=='\t'||c=='\f';
    }
    static final class Preview {
        final Set<URI> videos=new HashSet<>(),posters=new HashSet<>();
        boolean embedded;
        final String mime;
        final List<URI> links;
        final String title,description,source;
        final Map<URI,String> variants;
        final String digest;
        // A video URI can occur more than once with different audio. Bind by row.
        final List<HlsVod.Variant> qualities=new ArrayList<>();
        static Preview qualities(HlsVod master){
            Preview result=new Preview("hls-master",new ArrayList<>());
            for(HlsVod.Variant choice:master.choices){
                result.links.add(choice.link);
                result.qualities.add(choice);
            }
            return result;
        }
        Preview(String mime,List<URI> links){this(mime,links,"","","");}
        Preview(String mime,List<URI> links,String title,String description,String source){
            this(mime,links,title,description,source,Collections.emptyMap());
        }
        Preview(String mime,List<URI> links,String title,String description,String source,Map<URI,String> variants){
            this(mime,links,title,description,source,variants,null);
        }
        Preview(String mime,List<URI> links,String title,String description,String source,Map<URI,String> variants,String digest){
            this.digest=digest;
            this.mime=mime;this.links=links;this.title=title;this.description=description;this.source=source;
            this.variants=variants;
        }
        List<Item> selected(boolean[] checked,String tags)throws Problem{
            if(checked.length!=links.size()||source.isEmpty())throw new Problem("Review the page again.");
            List<String> urls=new ArrayList<>();
            for(int i=0;i<checked.length;i++)if(checked[i])urls.add(links.get(i).toASCIIString());
            return selection(urls,Collections.emptyList(),source,null,tags);
        }
        String optionLabel(int i){
            return qualities.isEmpty()?label(links.get(i)):qualities.get(i).label;
        }
        String label(URI uri){
            if(!qualities.isEmpty()){
                int i=links.indexOf(uri);
                if(i>=0)return i==links.lastIndexOf(uri)?qualities.get(i).label:"Select a video and audio track";
            }
            String hint=variants.getOrDefault(uri,""),path=uri.getRawPath();
            String kind=DashVod.manifest(uri)?"DASH manifest · ":HlsVod.playlist(uri)?"HLS playlist · ":videos.contains(uri)?"Video link · ":posters.contains(uri)?"Poster image · ":"";
            return kind+uri.getHost()+(hint.isEmpty()?"":" · page says "+hint)+"\n"+
                    (path.length()>90?"…"+path.substring(path.length()-90):path);
        }
    }
    void cancel(){
        HttpsURLConnection c=active;
        if(c!=null)new Thread(c::disconnect,"Cancel web capture").start();
    }
    Preview preview(URI address,File file,BooleanSupplier cancelled,IntConsumer progress)throws IOException{
        return preview(address,file,cancelled,progress,false);
    }
    Preview preview(URI address,File file,BooleanSupplier cancelled,IntConsumer progress,boolean videoOnly)throws IOException{
        return preview(address,file,cancelled,progress,videoOnly,0);
    }
    static final class ApprovalRequired extends IOException{
        final long bytes;
        ApprovalRequired(long size){bytes=size;}
    }
    Preview preview(URI address,File file,BooleanSupplier cancelled,IntConsumer progress,boolean videoOnly,long approved)throws IOException{
        URI uri=checked(address.toASCIIString());
        if(stream(uri))throw new Problem(STREAM_HELP);
        HttpsURLConnection c=open(uri,cancelled);
        try{return response(c,uri,file,cancelled,progress,videoOnly,approved);}
        finally{active=null;c.disconnect();}
    }
    int fetch(URI address,OutputStream out,int max,BooleanSupplier stop,IntConsumer progress)throws IOException{
        URI uri=checked(address.toASCIIString());
        HttpsURLConnection c=open(uri,stop);
        try{
            c.setRequestProperty("Accept","application/dash+xml, application/vnd.apple.mpegurl, application/x-mpegURL, video/mp2t, video/mp4, audio/mp4, video/iso.segment, audio/iso.segment, application/octet-stream");
            return HlsVod.copy(c,HlsVod.playlist(uri),out,max,stop,progress);
        }finally{active=null;c.disconnect();}
    }
    private HttpsURLConnection open(URI uri,BooleanSupplier cancelled)throws IOException{
        if(cancelled.getAsBoolean())throw new InterruptedIOException();
        InetAddress[] addresses=InetAddress.getAllByName(uri.getHost());
        if(addresses.length==0)throw new Problem("Could not resolve this site.");
        for(InetAddress ip:addresses)if(!external(ip))throw new Problem("Private network addresses are not supported.");
        if(cancelled.getAsBoolean())throw new InterruptedIOException();
        HttpsURLConnection c=(HttpsURLConnection)uri.toURL().openConnection(Proxy.NO_PROXY);
        active=c;
        try{
            c.setInstanceFollowRedirects(false);c.setAllowUserInteraction(false);
            c.setConnectTimeout(8500);c.setReadTimeout(12000);c.setUseCaches(false);
            c.setRequestProperty("Accept","image/*, video/*, text/html;q=0.8, application/octet-stream;q=0.6");
            c.setRequestProperty("Accept-Encoding","identity");
            if(cancelled.getAsBoolean())throw new InterruptedIOException();
            return c;
        }catch(IOException|RuntimeException e){active=null;c.disconnect();throw e;}
    }
    // Process a single HTTPS response. Redirects require another explicit review.
    static Preview response(HttpsURLConnection c,URI uri,File file,BooleanSupplier cancelled,IntConsumer progress)throws IOException{
        return response(c,uri,file,cancelled,progress,false);
    }
    static Preview response(HttpsURLConnection c,URI uri,File file,BooleanSupplier cancelled,IntConsumer progress,boolean videoOnly)throws IOException{
        return response(c,uri,file,cancelled,progress,videoOnly,0);
    }
    static Preview response(HttpsURLConnection c,URI uri,File file,BooleanSupplier cancelled,IntConsumer progress,boolean videoOnly,long approved)throws IOException{
        int status=c.getResponseCode();
        if(status==301||status==302||status==303||status==307||status==308){
            String target=c.getHeaderField("Location");
            if(target==null||target.length()>4096)throw new Problem("No redirect target available.");
            return new Preview("redirect",Collections.singletonList(checked(uri.resolve(target).toASCIIString())));
        }
        if(status==206||c.getHeaderField("Content-Range")!=null)throw new Problem(STREAM_HELP);
        if(status==401||status==403)throw new Problem("Access refused (HTTP "+status+"). WingShelf does not use browser logins.");
        if(status!=200)throw new Problem("HTTP "+status+". No file was saved.");
        String mime=c.getContentType();
        mime=mime==null?"application/octet-stream":mime.split(";",2)[0].trim().toLowerCase(Locale.ROOT);
        long size=c.getContentLengthLong();
        if(videoOnly&&size>MAX_BYTES&&("video/mp4".equals(mime)||"application/mp4".equals(mime))){
            if(c.getHeaderField("Transfer-Encoding")!=null||
                    (c.getContentEncoding()!=null&&!"identity".equalsIgnoreCase(c.getContentEncoding())))
                throw new Problem("Large videos need a fixed, unencoded response.");
            if(size>LocalLibrary.MAX_MEDIA)throw new Problem("This video exceeds the 2 GiB library limit.");
            requireSpace(file.getParentFile().getUsableSpace(),2*size);
            if(approved!=size)throw new ApprovalRequired(size);
        }
        if(cancelled.getAsBoolean())throw new InterruptedIOException();
        try(InputStream in=new BufferedInputStream(c.getInputStream())){
            return read(uri,mime,size,in,file,cancelled,progress,videoOnly);
        }
    }
    static Preview read(URI uri,String mime,long knownSize,InputStream in,File file,BooleanSupplier cancelled)throws IOException{
        return read(uri,mime,knownSize,in,file,cancelled,bytes->{});
    }
    static Preview read(URI uri,String mime,long knownSize,InputStream in,File file,BooleanSupplier cancelled,
                        IntConsumer progress)throws IOException{
        return read(uri,mime,knownSize,in,file,cancelled,progress,false);
    }
    private static Preview read(URI uri,String mime,long knownSize,InputStream in,File file,BooleanSupplier cancelled,
                                IntConsumer progress,boolean videoOnly)throws IOException{
        return read(uri,mime,knownSize,in,file,cancelled,progress,videoOnly,()->file.getParentFile().getUsableSpace());
    }

    // Free space is a moving upper bound, never a reservation. Keep room for the
    // catalog snapshot and filesystem overhead in addition to the normal reserve.
    static void requireSpace(long free,long pending)throws Problem{
        long margin=OfflineStore.RESERVE+OfflineStore.MAX_JSON+(8L<<20);
        if(pending<0||free<margin||pending>free-margin)throw new Problem("Not enough free storage for preview and save.");
    }

    static Preview read(URI uri,String mime,long knownSize,InputStream in,File file,BooleanSupplier cancelled,
                        IntConsumer progress,boolean videoOnly,LongSupplier free)throws IOException{
        if(stream(uri)||mime.equals("application/vnd.apple.mpegurl")||mime.equals("application/x-mpegurl")||
                mime.equals("application/dash+xml")||mime.equals("video/mp2t"))throw new Problem(STREAM_HELP);
        // Normalize transport labels only. ImportQueue still checks the signature,
        // declared type and complete MP4 box structure before offering Save.
        if("application/mp4".equals(mime))mime="video/mp4";
        if("binary/octet-stream".equals(mime))mime=MediaFormats.BINARY;
        boolean html="text/html".equals(mime)||"application/xhtml+xml".equals(mime);
        if(!html&&!MediaFormats.accepts(mime)&&!"image/jpg".equals(mime)&&!"video/x-m4v".equals(mime)&&!"video/mkv".equals(mime))
            throw new Problem("Share a supported image or video, or a page linking to one.");
        boolean large=!html&&knownSize>MAX_BYTES;
        if(large){
            if(!videoOnly||!"video/mp4".equals(mime))
                throw new Problem("Over 128 MiB, use a direct MP4 in Web video downloader or import from Files.");
            if(knownSize>LocalLibrary.MAX_MEDIA)throw new Problem("This video exceeds the 2 GiB library limit.");
            if(!file.isFile()||file.length()!=0)throw new Problem("Expected an empty preview file.");
        }
        boolean complete=false;
        try{
            if(large)requireSpace(free.getAsLong(),2*knownSize);
            Preview result=transfer(uri,mime,knownSize,in,file,cancelled,progress,videoOnly,free,html,large);
            if(large){
                requireSpace(free.getAsLong(),knownSize);
                try{
                    if(!"mp4".equals(ImportQueue.format(file,mime)))throw new IOException();
                }catch(Exception bad){throw new Problem("Expected a complete MP4 video.");}
                if(cancelled.getAsBoolean())throw new InterruptedIOException();
            }
            complete=true;
            return result;
        }finally{
            if(large&&!complete)file.delete(); // WebCapture also cleans up its scratch file.
        }
    }
    private static Preview transfer(URI uri,String mime,long knownSize,InputStream in,File file,
            BooleanSupplier cancelled,IntConsumer progress,boolean videoOnly,LongSupplier free,
            boolean html,boolean large)throws IOException{
        java.security.MessageDigest digest;
        try{digest=java.security.MessageDigest.getInstance("SHA-256");}
        catch(java.security.NoSuchAlgorithmException exception){throw new IOException(exception);}
        long total=0,reported=0;
        byte[] buffer=new byte[32768];
        // Existing two-minute budget plus one second per additional MiB, bounded by MAX_MEDIA.
        long extra=large?(knownSize-MAX_BYTES+(1L<<20)-1)>>20:0;
        long deadline=System.nanoTime()+(120+extra)*1_000_000_000L;
        ByteArrayOutputStream page=html?new ByteArrayOutputStream():null;
        try(OutputStream out=html?page:new BufferedOutputStream(new FileOutputStream(file))){
            while(true){
                if(cancelled.getAsBoolean()||System.nanoTime()-deadline>=0)throw new InterruptedIOException();
                if(html&&total==MAX_PAGE)break;
                int n=in.read(buffer,0,html?Math.min(buffer.length,MAX_PAGE-(int)total):buffer.length);
                if(cancelled.getAsBoolean()||System.nanoTime()-deadline>=0)throw new InterruptedIOException();
                if(n<0)break;
                if(n==0)throw new InterruptedIOException();
                total+=n;
                if(knownSize>=0&&total>knownSize)throw new Problem("Unexpected response length.");
                if(!html)digest.update(buffer,0,n);
                if(!large&&total>MAX_BYTES)throw new Problem("File exceeds the 128 MB capture limit.");
                if(large)requireSpace(free.getAsLong(),2*knownSize-total+n);
                else if(!html&&free.getAsLong()<OfflineStore.RESERVE+n)
                    throw new Problem("Not enough free storage.");
                out.write(buffer,0,n);
                if(!html&&(reported==0||total-reported>=1024*1024)){
                    progress.accept((int)Math.min(total,Integer.MAX_VALUE));reported=total;
                }
            }
        }
        if(html){
            if(total<MAX_PAGE&&knownSize>=0&&total!=knownSize)throw new Problem("Incomplete page. Try again.");
            Preview preview=inspect(uri,new String(page.toByteArray(),StandardCharsets.UTF_8),mime,videoOnly);
            if(videoOnly&&preview.links.isEmpty())throw new Problem("No direct video or finite HLS/DASH link in this page. Browser-only players and protected streams cannot be imported.");
            if(preview.links.isEmpty()&&preview.embedded)throw new Problem(STREAM_HELP);
            if(preview.links.isEmpty())throw new Problem("No public media links found. Share a file or a direct media link.");
            return preview;
        }
        if(total==0||(knownSize>=0&&knownSize!=total))throw new Problem("Incomplete response. Try loading again.");
        if(total!=reported)progress.accept((int)Math.min(total,Integer.MAX_VALUE));
        if(cancelled.getAsBoolean()||System.nanoTime()-deadline>=0)throw new InterruptedIOException();
        return new Preview(mime,Collections.emptyList(),"","","",Collections.emptyMap(),ImportQueue.digest(digest));
    }
}
