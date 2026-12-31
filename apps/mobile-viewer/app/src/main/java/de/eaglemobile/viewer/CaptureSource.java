package de.eaglemobile.viewer;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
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
    private static final Pattern START=Pattern.compile("(?i)<(meta|img|video|source)\\s+");
    private static final Pattern ATTRIBUTE=Pattern.compile(
            "(?i)(?:^|\\s)(property|name|content|src|poster)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s\"'<>]+))");
    private volatile HttpsURLConnection active;
    static final class Problem extends IOException { Problem(String text){super(text);} }
    static String shared(String input){
        if(input==null||input.length()>16384)return "";
        Matcher m=TEXT.matcher(input);
        if(!m.find())return "";
        String link=m.group();
        return link.length()<=4096?link:"";
    }
    static URI checked(String input)throws Problem{
        if(input!=null&&input.length()<=4096)try{
            URI uri=new URI(input.trim());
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
        if(urls.isEmpty()||urls.size()>12||(!titles.isEmpty()&&titles.size()!=urls.size()))
            throw new Problem("Invalid capture selection.");
        String page=source==null?"":publicSource(checked(source));
        List<Item> items=new ArrayList<>();
        Set<String> seen=new HashSet<>();
        for(int i=0;i<urls.size();i++){
            String link=checked(urls.get(i)).toASCIIString();
            if(!seen.add(link))throw new Problem("Repeated capture link.");
            items.add(new Item(link,page,titles.isEmpty()?"":titles.get(i),description==null?"":description));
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
    private static Preview inspect(URI page,String text,String mime){
        String title="",description="";
        LinkedHashSet<URI> links=new LinkedHashSet<>();
        if(text.length()>MAX_PAGE)text=text.substring(0,MAX_PAGE);
        Matcher tag=START.matcher(text);
        int start=0,visited=0;
        while(links.size()<MAX_CHOICES&&visited++<1500&&tag.find(start)){
            int end=text.indexOf('>',tag.end());
            if(end<0)break;
            start=end+1;
            if(end-tag.end()>8192)continue;
            String type=tag.group(1).toLowerCase(Locale.ROOT);
            Matcher attr=ATTRIBUTE.matcher(text.substring(tag.end(),end));
            Map<String,String> attrs=new HashMap<>();
            while(attr.find()){
                String val=attr.group(2)!=null?attr.group(2):attr.group(3)!=null?attr.group(3):attr.group(4);
                attrs.put(attr.group(1).toLowerCase(Locale.ROOT),val.replace("&amp;","&").replace("&#38;","&"));
            }
            String target;
            if(type.equals("meta")){
                String role=attrs.getOrDefault("property",attrs.getOrDefault("name",""));
                String value=attrs.getOrDefault("content","").trim();
                if(title.isEmpty()&&role.matches("(?i)(og|twitter):title")&&value.length()<=240)title=value;
                if(description.isEmpty()&&role.matches("(?i)((og|twitter):)?description")&&value.length()<=500)description=value;
                if(!role.matches("(?i)(og|twitter):(video|image)(:(url|src|secure_url))?"))continue;
                target=attrs.get("content");
            }else target=attrs.getOrDefault("src",attrs.get("poster"));
            if(target==null||target.trim().isEmpty()||target.length()>4096)continue;
            try{
                URI candidate=checked(page.resolve(target.trim()).toASCIIString());
                if(!page.equals(candidate))links.add(candidate);
            }catch(IllegalArgumentException|Problem ignored){}
        }
        return new Preview(mime,new ArrayList<>(links),title,description,publicSource(page));
    }
    static final class Preview {
        final String mime;
        final List<URI> links;
        final String title,description,source;
        Preview(String mime,List<URI> links){this(mime,links,"","","");}
        Preview(String mime,List<URI> links,String title,String description,String source){
            this.mime=mime;this.links=links;this.title=title;this.description=description;this.source=source;
        }
    }
    void cancel(){
        HttpsURLConnection c=active;
        if(c!=null)new Thread(c::disconnect,"Cancel web capture").start();
    }
    Preview preview(URI address,File file,BooleanSupplier cancelled,IntConsumer progress)throws IOException{
        URI uri=checked(address.toASCIIString());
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
            int status=c.getResponseCode();
            if(status==301||status==302||status==303||status==307||status==308){
                String target=c.getHeaderField("Location");
                if(target==null||target.length()>4096)throw new Problem("No redirect target available.");
                return new Preview("redirect",Collections.singletonList(checked(uri.resolve(target).toASCIIString())));
            }
            if(status!=200)throw new Problem("HTTP "+status+". Share the file from your browser instead.");
            String mime=c.getContentType();
            mime=mime==null?"application/octet-stream":mime.split(";",2)[0].trim().toLowerCase(Locale.ROOT);
            try(InputStream in=new BufferedInputStream(c.getInputStream())){
                return read(uri,mime,c.getContentLengthLong(),in,file,cancelled,progress);
            }
        }finally{active=null;c.disconnect();}
    }
    static Preview read(URI uri,String mime,long knownSize,InputStream in,File file,BooleanSupplier cancelled)throws IOException{
        return read(uri,mime,knownSize,in,file,cancelled,bytes->{});
    }
    static Preview read(URI uri,String mime,long knownSize,InputStream in,File file,BooleanSupplier cancelled,
                        IntConsumer progress)throws IOException{
        boolean html="text/html".equals(mime)||"application/xhtml+xml".equals(mime);
        if(!html&&!MediaFormats.accepts(mime)&&!"image/jpg".equals(mime)&&!"video/x-m4v".equals(mime))
            throw new Problem("Share a supported image or video, or a page linking to one.");
        if(!html&&knownSize>MAX_BYTES)throw new Problem("For files over 128 MB, download in the browser and import from Files.");
        int total=0,reported=0;
        byte[] buffer=new byte[32768];
        long deadline=System.nanoTime()+120000000000L;
        ByteArrayOutputStream page=html?new ByteArrayOutputStream():null;
        try(OutputStream out=html?page:new BufferedOutputStream(new FileOutputStream(file))){
            while(true){
                if(cancelled.getAsBoolean()||System.nanoTime()>deadline)throw new InterruptedIOException();
                if(html&&total==MAX_PAGE)break;
                int n=in.read(buffer,0,html?Math.min(buffer.length,MAX_PAGE-total):buffer.length);
                if(n<0)break;
                total+=n;
                if(total>MAX_BYTES)throw new Problem("File exceeds the 128 MB capture limit.");
                if(!html&&file.getParentFile().getUsableSpace()<64L*1024*1024+n)
                    throw new Problem("Not enough free storage.");
                out.write(buffer,0,n);
                if(!html&&(reported==0||total-reported>=1024*1024)){
                    progress.accept(total);reported=total;
                }
            }
        }
        if(html){
            Preview preview=inspect(uri,new String(page.toByteArray(),StandardCharsets.UTF_8),mime);
            if(preview.links.isEmpty())throw new Problem("No public media links found. Share a file or a direct media link.");
            return preview;
        }
        if(total==0||(knownSize>=0&&knownSize!=total))throw new Problem("Incomplete response. Try loading again.");
        if(total!=reported)progress.accept(total);
        return new Preview(mime,Collections.emptyList());
    }
}
