package de.eaglemobile.viewer;

import java.io.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.*;
import org.xml.sax.InputSource;

/** Finite, single-period, separate AVC/AAC fMP4 with an explicit, bounded timeline. */
final class DashVod {
    private static final int MAX_XML=65536;
    private static final String NS="urn:mpeg:dash:schema:mpd:2011";
    private static final String HELP="Use a static, unencrypted DASH video with one AVC and one AAC track, same-site numbered fragments and no ranges.";
    final List<URI> video=new ArrayList<>(),audio=new ArrayList<>();
    private final Set<URI> resources=new HashSet<>();
    long ms;
    private final HlsVod.Profile profile;
    private DashVod(HlsVod.Profile profile){this.profile=profile;}

    static boolean manifest(URI uri){
        return uri.getPath().toLowerCase(Locale.ROOT).endsWith(".mpd")&&!HlsVod.ranged(uri);
    }
    private static void require(boolean ok)throws CaptureSource.Problem{
        if(!ok)throw new CaptureSource.Problem(HELP);
    }
    private static List<Element> children(Element parent,String allowed)throws CaptureSource.Problem{
        List<Element> result=new ArrayList<>();
        for(Node n=parent.getFirstChild();n!=null;n=n.getNextSibling()){
            if(n.getNodeType()==Node.TEXT_NODE&&n.getNodeValue().trim().isEmpty())continue;
            require(n instanceof Element&&NS.equals(n.getNamespaceURI())&&n.getLocalName().matches(allowed));
            result.add((Element)n);
        }
        return result;
    }
    private static void attrs(Element e,String allowed)throws CaptureSource.Problem{
        NamedNodeMap map=e.getAttributes();
        for(int i=0;i<map.getLength();i++){
            Node n=map.item(i);
            if("http://www.w3.org/2000/xmlns/".equals(n.getNamespaceURI()))continue;
            // A schema hint is metadata only. Validation and external lookups stay disabled.
            if("MPD".equals(e.getLocalName())&&"http://www.w3.org/2001/XMLSchema-instance".equals(n.getNamespaceURI())
                    &&"schemaLocation".equals(n.getLocalName()))continue;
            require(n.getNamespaceURI()==null&&n.getNodeName().matches(allowed));
        }
    }
    private static long number(Element e,String key,long fallback)throws CaptureSource.Problem{
        if(!e.hasAttribute(key))return fallback;
        String s=e.getAttribute(key);
        require(s.matches("[0-9]{1,9}"));
        return Long.parseLong(s);
    }
    static DashVod parse(URI url,String xml)throws CaptureSource.Problem{
        return parse(url,xml,HlsVod.Profile.STANDARD);
    }
    static DashVod parse(URI url,String xml,HlsVod.Profile profile)throws CaptureSource.Problem{
        try{
            // Character input only. Exclude every declaration (including DTD and entities)
            // before XML parsing, independently of platform-specific factory features.
            require(manifest(url)&&xml.length()<=MAX_XML&&!xml.contains("<!")&&xml.indexOf(0)<0);
            int tags=0;
            for(int i=0;i<xml.length();i++)if(xml.charAt(i)=='<')require(++tags<=256);
            DocumentBuilderFactory factory=DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setExpandEntityReferences(false);
            javax.xml.parsers.DocumentBuilder builder=factory.newDocumentBuilder();
            builder.setEntityResolver((pub,sys)->{throw new org.xml.sax.SAXException("External reference");});
            Element root=builder.parse(new InputSource(new StringReader(xml))).getDocumentElement();
            require(NS.equals(root.getNamespaceURI())&&"MPD".equals(root.getLocalName()));
            attrs(root,"type|mediaPresentationDuration|profiles|minBufferTime|maxSegmentDuration|id");
            require("static".equals(root.getAttribute("type")));
            DashVod plan=new DashVod(profile);
            String duration=root.getAttribute("mediaPresentationDuration");
            require(duration.matches("PT(?:[0-9]{1,2}M)?(?:[0-9]{1,3}(?:[.][0-9]{1,6})?S)?"));
            plan.ms=Duration.parse(duration).toMillis();
            require(plan.ms>0&&plan.ms<=profile.seconds*1000L);
            List<Element> periods=new ArrayList<>();
            for(Element item:children(root,"Period|ProgramInformation|ServiceDescription")){
                if("Period".equals(item.getLocalName()))periods.add(item);
                else{attrs(item,"id");require(children(item,"").isEmpty());}
            }
            require(periods.size()==1);
            Element period=periods.get(0);
            attrs(period,"id|start|duration");
            if(period.hasAttribute("start"))require(Duration.parse(period.getAttribute("start")).isZero());
            if(period.hasAttribute("duration"))require(Duration.parse(period.getAttribute("duration")).toMillis()==plan.ms);
            for(Element set:children(period,"AdaptationSet"))plan.track(url,set);
            require(!plan.video.isEmpty()&&!plan.audio.isEmpty());
            return plan;
        }catch(Exception bad){throw new CaptureSource.Problem(HELP);}
    }
    private static String field(Element rep,Element set,String name)throws CaptureSource.Problem{
        String base=set.getAttribute(name);
        if(!rep.hasAttribute(name))return base;
        String value=rep.getAttribute(name);
        require(base.isEmpty()||value.equals(base));
        return value;
    }
    private void track(URI url,Element set)throws CaptureSource.Problem{
        String common="id|mimeType|codecs|width|height|frameRate|audioSamplingRate|sar|contentType";
        attrs(set,common+"|bitstreamSwitching|lang|segmentAlignment|startWithSAP|par|maxWidth|maxHeight|maxFrameRate");
        Element rep=null,template=null;
        for(Element e:children(set,"Representation|SegmentTemplate")){
            if(e.getLocalName().equals("Representation")){require(rep==null);rep=e;}
            else{require(template==null);template=e;}
        }
        require(rep!=null);
        attrs(rep,common+"|bandwidth|startWithSAP");
        boolean channels=false;
        for(Element e:children(rep,"SegmentTemplate|AudioChannelConfiguration")){
            if("AudioChannelConfiguration".equals(e.getLocalName())){
                attrs(e,"schemeIdUri|value");
                require(!channels&&children(e,"").isEmpty()&&e.getAttribute("value").matches("[12]")
                        &&"urn:mpeg:dash:23003:3:audio_channel_configuration:2011".equals(e.getAttribute("schemeIdUri")));
                channels=true;
                continue;
            }
            require(template==null);template=e;
        }
        require(template!=null);
        String mime=field(rep,set,"mimeType"),codec=field(rep,set,"codecs");
        boolean picture=mime.equals("video/mp4");
        require(!picture||!channels);
        require(picture?codec.matches("avc1[.][0-9A-Fa-f]{6}"):mime.equals("audio/mp4")&&codec.equals("mp4a.40.2"));
        String type=field(rep,set,"contentType");
        require(type.isEmpty()||type.equals(picture?"video":"audio"));
        List<URI> out=picture?video:audio;
        require(out.isEmpty());
        String id=rep.getAttribute("id");
        require(id.matches("[a-zA-Z0-9_-]{1,64}"));
        attrs(template,"timescale|startNumber|initialization|media|duration|presentationTimeOffset");
        long scale=number(template,"timescale",1),first=number(template,"startNumber",1);
        require(scale>0&&scale<=10000000&&number(template,"presentationTimeOffset",0)==0);
        String init=template.getAttribute("initialization").replace("$RepresentationID$",id);
        String media=template.getAttribute("media").replace("$RepresentationID$",id);
        require(media.contains("$Number$"));
        add(url,out,init);
        List<Element> timelines=children(template,"SegmentTimeline");
        long count=0;
        if(timelines.isEmpty()){
            long d=number(template,"duration",0);
            require(d>0);
            count=(ms*scale+1000*d-1)/(1000*d);
        }else{
            require(timelines.size()==1&&!template.hasAttribute("duration"));
            Element timeline=timelines.get(0);
            attrs(timeline,"");
            long end=0;
            for(Element s:children(timeline,"S")){
                attrs(s,"d|t|r");
                require(children(s,"").isEmpty()&&number(s,"t",end)==end);
                long d=number(s,"d",0),n=number(s,"r",0)+1;
                count+=n;
                require(d>0&&count<=profile.parts);
                end+=n*d;
            }
            require(Math.abs(end*1000/scale-ms)<=50);
        }
        require(count>0&&count<=profile.parts);
        for(int i=0;i<count;i++)add(url,out,media.replace("$Number$",Long.toString(first+i)));
    }
    private void add(URI page,List<URI> out,String raw)throws CaptureSource.Problem{
        require(!raw.contains("$")&&!raw.contains("#")&&raw.length()<=4096);
        URI part=CaptureSource.checked(page.resolve(raw).toASCIIString());
        require(page.getHost().equalsIgnoreCase(part.getHost())&&!HlsVod.ranged(part)
                &&part.getPath().toLowerCase(Locale.ROOT).matches(".*[.](mp4|m4s)")
                &&resources.add(part)&&resources.size()<=profile.parts+2);
        out.add(part);
    }
    static long pull(URI page,File v,File a,BooleanSupplier stop,IntConsumer progress,HlsVod.Fetch fetch)throws IOException{
        return pull(page,v,a,stop,progress,fetch,HlsVod.Profile.STANDARD);
    }
    static long pull(URI page,File v,File a,BooleanSupplier stop,IntConsumer progress,HlsVod.Fetch fetch,
                     HlsVod.Profile profile)throws IOException{
        if(stop.getAsBoolean())throw new InterruptedIOException();
        ByteArrayOutputStream xml=new ByteArrayOutputStream();
        int length=fetch.get(page,xml,MAX_XML,stop,n->{});
        require(length==xml.size()&&length<=MAX_XML);
        String text=StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(xml.toByteArray())).toString();
        DashVod plan=parse(page,text.startsWith("\uFEFF")?text.substring(1):text,profile);
        int total=0;
        for(List<URI> track:Arrays.asList(plan.video,plan.audio)){
            try(OutputStream out=new BufferedOutputStream(new FileOutputStream(track==plan.video?v:a))){
                for(URI part:track){
                    if(stop.getAsBoolean())throw new InterruptedIOException();
                    int offset=total,remaining=profile.bytes-offset;
                    require(remaining>0);
                    int n=fetch.get(part,out,remaining,stop,k->progress.accept(offset+k));
                    require(n>0&&n<=remaining);
                    total+=n;
                }
            }
        }
        return plan.ms;
    }
}
