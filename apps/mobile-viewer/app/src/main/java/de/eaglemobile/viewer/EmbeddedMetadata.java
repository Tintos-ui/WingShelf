package de.eaglemobile.viewer;

import java.io.*;
import java.net.URI;
import java.nio.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import javax.xml.parsers.SAXParserFactory;
import org.json.*;
import org.xml.sax.*;
import org.xml.sax.helpers.DefaultHandler;
import static java.nio.charset.StandardCharsets.*;

/** Reads selected properties of authorized local originals. Never decodes pixels, follows
 * references or returns arbitrary metadata. All offsets are relative to a checked container. */
final class EmbeddedMetadata {
    private static final String XMP_HEADER = "http://ns.adobe.com/xap/1.0/\0";
    private static final int MAX_PACKET = 256 * 1024;
    private static final class Limit extends Exception {}
    private final JSONObject values = new JSONObject(), sources = new JSONObject();
    private final RandomAccessFile input;
    private final long size;
    private int bytesLeft = 1024 * 1024, stepsLeft = 16384, tiffTextLeft = MAX_PACKET;
    private boolean partial;

    private EmbeddedMetadata(RandomAccessFile input) throws IOException {
        this.input = input;
        size = input.length();
    }

    static JSONObject inspect(File file, String displayName) {
        JSONObject result = new JSONObject();
        try {
            result.put("status","unavailable").put("values",new JSONObject()).put("sources",new JSONObject());
            if (file == null || !Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS)) return result;
            try (RandomAccessFile input = new RandomAccessFile(file,"r")) {
                EmbeddedMetadata reader = new EmbeddedMetadata(input);
                try {
                    if (!reader.read()) {
                        String name = displayName == null ? "" : displayName.toLowerCase(Locale.ROOT);
                        boolean expected = name.matches("(?s).*\\.(jpe?g|png|gif|webp|mp4|mov|3gp|webm)$");
                        return result.put("status",expected ? "malformed" : "unsupported");
                    }
                } catch (Limit capped) {
                    reader.partial = true;
                } catch (EOFException | RuntimeException | SAXException | CharacterCodingException invalid) {
                    return result.put("status","malformed");
                }
                if (input.length() != reader.size) return result;
                result.put("status",reader.partial ? "partial" : "ok")
                      .put("values",reader.values).put("sources",reader.sources);
            }
        } catch (Exception unavailable) {
            // A local copy can disappear while switching libraries or clearing storage.
        }
        return result;
    }

    private static void require(boolean valid) throws EOFException {
        if (!valid) throw new EOFException();
    }

    private void step() throws Limit {
        if (--stepsLeft < 0 || Thread.currentThread().isInterrupted()) throw new Limit();
    }

    private byte[] at(long pos, long length) throws Exception {
        step();
        require(pos >= 0 && length >= 0 && length <= size - pos);
        if (length > MAX_PACKET || length > bytesLeft) throw new Limit();
        bytesLeft -= (int)length;
        byte[] bytes = new byte[(int)length];
        input.seek(pos);
        input.readFully(bytes);
        return bytes;
    }

    private static int u16(byte[] b, int pos) { return ((b[pos]&255)<<8) | (b[pos+1]&255); }
    private static int le16(byte[] b, int pos) { return (b[pos]&255) | ((b[pos+1]&255)<<8); }
    private static long u32(byte[] b, int pos) { return ByteBuffer.wrap(b).getInt(pos) & 0xffffffffL; }
    private static String text(byte[] b) { return new String(b, ISO_8859_1); }
    private static boolean starts(byte[] b, String prefix) {
        if (b.length < prefix.length()) return false;
        for (int i=0; i<prefix.length(); i++) if ((b[i]&255) != prefix.charAt(i)) return false;
        return true;
    }

    private void put(String key, Object value, String source) throws Exception {
        if (value instanceof String) {
            String s = ((String)value).trim();
            if (s.isEmpty()) return;
            if (s.length() > 4096 || s.indexOf('\0') >= 0) { partial = true; return; }
            if (key.equals("url")) {
                try {
                    URI url = URI.create(s);
                    if (url.getHost()==null || url.getUserInfo()!=null ||
                            !("https".equalsIgnoreCase(url.getScheme()) || "http".equalsIgnoreCase(url.getScheme()))) return;
                } catch (IllegalArgumentException ignored) { return; }
            }
            value = s;
        }
        String previous = sources.optString(key);
        if (!previous.isEmpty()) {
            // Prefer richer descriptive metadata, independent of packet order.
            List<String> rank = Arrays.asList("EXIF","IPTC","XMP");
            if (rank.indexOf(source) < rank.indexOf(previous)) return;
            if (previous.equals(source) && !key.equals("tags")) return;
        }
        if (key.equals("tags")) {
            JSONArray tags = previous.equals(source) ? values.getJSONArray(key) : new JSONArray();
            if (tags.length() >= 128 || value.toString().length() > 256) { partial = true; return; }
            for (int i=0; i<tags.length(); i++) if (value.equals(tags.optString(i))) return;
            value = tags.put(value);
        }
        values.put(key,value);
        sources.put(key,source);
    }

    private void dimensions(long width, long height) throws Exception {
        require(width>0 && height>0 && width<=Integer.MAX_VALUE && height<=Integer.MAX_VALUE);
        put("width",width,values.getString("format"));
        put("height",height,values.getString("format"));
    }

    private boolean read() throws Exception {
        byte[] header = at(0,Math.min(16,size));
        String type;
        if (starts(header,"\377\330")) type = "JPEG";
        else if (starts(header,"\211PNG\r\n\032\n")) type = "PNG";
        else if (starts(header,"GIF87a") || starts(header,"GIF89a")) type = "GIF";
        else if (starts(header,"RIFF") && text(header).startsWith("WEBP",8)) type = "WebP";
        else if (header.length>=12 && text(header).startsWith("ftyp",4)) {
            String brand = text(header).substring(8,12);
            if (brand.equals("qt  ")) type = "MOV";
            else if (brand.startsWith("3gp")) type = "3GP";
            else if (brand.matches("isom|iso[2-9]|mp4[12]|avc1|M4V |MSNV|dash")) type = "MP4";
            else return false;
        } else if (starts(header,"\032\105\337\243") && text(at(0,Math.min(size,4096))).contains("webm")) type = "WebM";
        else return false;
        put("bytes",size,"File");
        put("format",type,"File");
        switch (type) {
            case "JPEG": jpeg(); break;
            case "PNG": png(); break;
            case "GIF": gif(header); break;
            case "WebP": webp(); break;
            case "WebM": webm(0,size,0); break;
            default: boxes(0,size,0,type);
        }
        require(values.has("width"));
        return true;
    }

    private void jpeg() throws Exception {
        long pos = 2;
        while (pos<size) {
            byte[] marker = at(pos,2);
            require((marker[0]&255)==255);
            int kind = marker[1]&255;
            if (kind==255) { pos++; continue; }
            if (kind==217) throw new EOFException(); // End of image before a scan.
            int len = u16(at(pos+2,2),0)-2;
            pos += 4;
            require(len>=0 && len<=size-pos);
            if (kind==218) {
                require(len>=6 && pos+len<size);
                return; // Entropy-coded scan, no image decode.
            }
            if (kind==225) {
                byte[] packet = at(pos,len);
                if (starts(packet,"Exif\0\0")) exif(packet);
                else if (starts(packet,XMP_HEADER)) xmp(packet,XMP_HEADER.length());
            } else if (kind==237) iptc(at(pos,len));
            else if (kind>=192 && kind<=207 && kind!=196 && kind!=200 && kind!=204) {
                require(len>=6);
                byte[] sof = at(pos,5);
                dimensions(u16(sof,3),u16(sof,1));
            }
            pos += len;
        }
        throw new EOFException();
    }

    // Only IFD0 and the EXIF subdirectory. Do not follow GPS, MakerNote or thumbnail offsets.
    private void exif(byte[] packet) throws Exception {
        int base = starts(packet,"Exif\0\0") ? 6 : 0;
        ByteBuffer b = ByteBuffer.wrap(packet,base,packet.length-base).slice();
        short order = b.getShort(0);
        require(order==0x4949 || order==0x4d4d);
        if (order==0x4949) b.order(ByteOrder.LITTLE_ENDIAN);
        require(b.getShort(2)==42);
        int directory = b.getInt(4);
        String fallback = null;
        for (int pass=0; pass<2 && directory!=0; pass++) {
            require(directory>=8 && directory<=b.limit()-2);
            int count = b.getShort(directory)&65535;
            require(count <= (b.limit()-directory-2)/12);
            int next = 0;
            for (int i=0; i<count; i++) {
                step();
                int p = directory+2+12*i, tag = b.getShort(p)&65535;
                int type = b.getShort(p+2)&65535, bytes = b.getInt(p+4);
                if (pass==0 && tag==0x8769 && type==4 && bytes==1) next=b.getInt(p+8);
                String key;
                switch (tag) {
                    case 0x010e: case 0x9c9c: key="annotation"; break;
                    case 0x013b: case 0x9c9d: key="creator"; break;
                    case 0x0132: case 0x9003: key="created"; break;
                    case 0x9c9b: key="name"; break;
                    case 0x9c9e: key="tags"; break;
                    default: continue;
                }
                boolean wide = tag>=0x9c9b;
                if (type!=(wide?1:2)) continue;
                int offset = bytes<=4 ? p+8 : b.getInt(p+8);
                require(offset>=0 && bytes>=0 && bytes<=b.limit()-offset);
                if (bytes>8192) { partial=true; continue; }
                // Multiple entries may reference one long string. Bound decoding work as well as file I/O.
                if (bytes>tiffTextLeft) throw new Limit();
                tiffTextLeft-=bytes;
                String value = new String(packet,base+offset,bytes,wide?UTF_16LE:ISO_8859_1).trim();
                if (tag==0x0132) fallback=value;
                else if (key.equals("tags")) keywords(value,"EXIF");
                else put(key,value,"EXIF");
            }
            directory = next;
        }
        if (fallback!=null) put("created",fallback,"EXIF");
    }

    private void keywords(String value,String source) throws Exception {
        for (String tag:value.split("[,;]",130)) put("tags",tag,source);
    }

    private void iptc(byte[] b) throws Exception {
        if (!starts(b,"Photoshop 3.0\0")) return;
        int pos = 14;
        while (pos < b.length) {
            step();
            require(b.length-pos>=12 && u32(b,pos)==0x3842494d); // 8BIM + resource ID + padded Pascal name
            int id = u16(b,pos+4);
            pos += 6 + (((b[pos+6]&255)+2)&~1);
            int length = (int)u32(b,pos);
            pos += 4;
            require(length>=0 && length<=b.length-pos);
            if (id==0x0404) {
                Charset charset = ISO_8859_1;
                for (int p=pos; p<pos+length;) {
                    step();
                    require(pos+length-p>=5 && b[p]==0x1c);
                    int record = b[p+1]&255, field = b[p+2]&255, n = u16(b,p+3);
                    p += 5;
                    require(n<=pos+length-p);
                    if (record==1 && field==90 && n==3 && b[p]==27 && b[p+1]=='%' && b[p+2]=='G') charset=UTF_8;
                    if (record==2) {
                        String key = field==5?"name":field==25?"tags":field==55?"created":field==80?"creator":
                                field==115?"url":field==120?"annotation":null;
                        if (key!=null) put(key,new String(b,p,n,charset),"IPTC");
                    }
                    p += n;
                }
            }
            pos += length + (length&1);
        }
    }

    private static String xmpKey(String namespace, String name) {
        if ("http://purl.org/dc/elements/1.1/".equals(namespace)) {
            switch (name) {
                case "title": return "name";
                case "description": return "annotation";
                case "subject": return "tags";
                case "creator": return "creator";
                case "source": return "url";
                case "date": return "created";
            }
        }
        if ("http://ns.adobe.com/xap/1.0/rights/".equals(namespace) && "WebStatement".equals(name)) return "url";
        if ("http://ns.adobe.com/photoshop/1.0/".equals(namespace) && "DateCreated".equals(name)
                || "http://ns.adobe.com/xap/1.0/".equals(namespace) && "CreateDate".equals(name)) return "created";
        return null;
    }

    private void xmp(byte[] b, int offset) throws Exception {
        // Decode before screening so an encoding declaration cannot bypass the DTD exclusion.
        String xml = UTF_8.newDecoder().decode(ByteBuffer.wrap(b,offset,b.length-offset)).toString().trim();
        if (xml.startsWith("\ufeff")) xml=xml.substring(1);
        require(!xml.contains("<!DOCTYPE") && !xml.contains("<!ENTITY") && xml.indexOf('\0')<0);
        SAXParserFactory factory = SAXParserFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.newSAXParser().parse(new InputSource(new StringReader(xml)),new DefaultHandler() {
            final String[] keys = new String[33];
            final StringBuilder content = new StringBuilder();
            int depth, nodes;
            @Override public InputSource resolveEntity(String publicId,String systemId) throws SAXException {
                throw new SAXException("External references are disabled");
            }
            void field(String key,String value) throws SAXException {
                if (key==null) return;
                try { put(key,value,"XMP"); }
                catch (Exception invalid) { throw new SAXException(invalid); }
            }
            @Override public void startElement(String uri,String local,String name,Attributes attrs) throws SAXException {
                if (++depth>=keys.length || ++nodes>4096 || attrs.getLength()>128) throw new SAXException("XMP limit");
                String key = xmpKey(uri,local);
                if ("http://www.w3.org/1999/02/22-rdf-syntax-ns#".equals(uri)
                        && ("Bag".equals(local)||"Alt".equals(local)||"Seq".equals(local)||"li".equals(local))) key=keys[depth-1];
                keys[depth]=key;
                content.setLength(0);
                for (int i=0;i<attrs.getLength();i++) field(xmpKey(attrs.getURI(i),attrs.getLocalName(i)),attrs.getValue(i));
            }
            @Override public void characters(char[] ch,int start,int length) {
                if (keys[depth]!=null) content.append(ch,start,length);
            }
            @Override public void endElement(String uri,String local,String name) throws SAXException {
                field(keys[depth--],content.toString());
                content.setLength(0);
            }
        });
    }

    private void png() throws Exception {
        long pos = 8;
        while (pos<size) {
            byte[] chunk = at(pos,8);
            long n = u32(chunk,0);
            String key = text(chunk).substring(4);
            require(n<=size-pos-12);
            pos += 8;
            if (pos==16) {
                require(key.equals("IHDR") && n==13);
                byte[] ihdr = at(pos,8);
                dimensions(u32(ihdr,0),u32(ihdr,4));
            } else if (key.equals("IEND")) { require(n==0); return; }
            else if (key.equals("eXIf")) exif(at(pos,n));
            else if (key.equals("tEXt") || key.equals("iTXt")) {
                byte[] b = at(pos,n);
                int p=0;
                while (p<b.length && b[p]!=0) p++;
                require(p>0 && p<=79 && p<b.length);
                String label = new String(b,0,p++,ISO_8859_1);
                boolean utf8 = key.equals("iTXt");
                if (utf8) {
                    require(p+2<=b.length);
                    if (b[p]!=0) { partial=true; pos+=n+4; continue; } // Never inflate compressed metadata.
                    p+=2;
                    for (int i=0;i<2;i++) {
                        while (p<b.length && b[p]!=0) p++;
                        require(p++<b.length);
                    }
                }
                if (label.equals("XML:com.adobe.xmp")) xmp(b,p);
                else {
                    String value = new String(b,p,b.length-p,utf8?UTF_8:ISO_8859_1);
                    switch (label) {
                        case "Title": put("name",value,"PNG"); break;
                        case "Description": case "Comment": put("annotation",value,"PNG"); break;
                        case "Author": put("creator",value,"PNG"); break;
                        case "Creation Time": put("created",value,"PNG"); break;
                        case "Keywords": keywords(value,"PNG"); break;
                        case "Source": put("url",value,"PNG"); break;
                    }
                }
            } else if (key.equals("zTXt")) partial=true;
            pos += n + 4;
        }
        throw new EOFException();
    }

    private static int palette(byte flags) {
        return flags<0 ? 6 << (flags&7) : 0;
    }

    private void gif(byte[] header) throws Exception {
        dimensions(le16(header,6),le16(header,8));
        long pos = 13+palette(header[10]);
        int frames=0, ticks=0, delay=0;
        while (pos<size) {
            int kind = at(pos++,1)[0]&255;
            if (kind==0x3b) {
                require(frames>0);
                if (ticks>0) put("duration",ticks/100.0,"GIF");
                return;
            }
            boolean comment = false;
            if (kind==0x2c) {
                pos += 10 + palette(at(pos,9)[8]); // descriptor, optional palette, LZW code size
                ticks+=delay; delay=0; frames++;
            } else if (kind==0x21) {
                int extension=at(pos++,1)[0]&255;
                if (extension==0xf9) {
                    byte[] control=at(pos,6);
                    require(control[0]==4 && control[5]==0);
                    delay=le16(control,2);
                    pos+=6;
                    continue;
                }
                comment=extension==0xfe;
            } else throw new EOFException();
            StringBuilder description = new StringBuilder();
            while (true) {
                int n=at(pos++,1)[0]&255;
                if (n==0) break;
                if (comment && description.length()<=4096) description.append(text(at(pos,n)));
                pos+=n;
            }
            if (comment) put("annotation",description.toString(),"GIF");
        }
        throw new EOFException();
    }

    private void webp() throws Exception {
        require((ByteBuffer.wrap(at(4,4)).order(ByteOrder.LITTLE_ENDIAN).getInt()&0xffffffffL)==size-8);
        for (long pos=12;pos<size;) {
            String type=text(at(pos,4));
            long n=ByteBuffer.wrap(at(pos+4,4)).order(ByteOrder.LITTLE_ENDIAN).getInt()&0xffffffffL;
            pos+=8;
            require(n+(n&1)<=size-pos);
            if (type.equals("EXIF")) exif(at(pos,n));
            else if (type.equals("XMP ")) xmp(at(pos,n),0);
            else if (type.equals("VP8X") || type.equals("VP8 ")) {
                require(n>=10);
                byte[] h=at(pos,10);
                if (type.equals("VP8X")) dimensions(1+le16(h,4)+((h[6]&255)<<16),1+le16(h,7)+((h[9]&255)<<16));
                else dimensions(le16(h,6)&16383,le16(h,8)&16383);
            } else if (type.equals("VP8L")) {
                require(n>=5);
                int packed=ByteBuffer.wrap(at(pos+1,4)).order(ByteOrder.LITTLE_ENDIAN).getInt();
                dimensions(1+(packed&16383),1+((packed>>14)&16383));
            }
            pos += n+(n&1);
        }
    }

    // ISO base media boxes can follow a multi-gigabyte mdat. Seek directly to each sibling.
    private void boxes(long pos,long end,int depth,String type) throws Exception {
        require(depth<=8);
        while (pos<end) {
            require(end-pos>=8);
            byte[] header=at(pos,8);
            String key=text(header).substring(4);
            long length=u32(header,0);
            boolean extended=length==1;
            if (length==0) length=end-pos;
            else if (extended) {
                require(end-pos>=16);
                length=ByteBuffer.wrap(at(pos+8,8)).getLong();
                require(length>=16);
            }
            require(length>=8 && length<=end-pos);
            long next=pos+length;
            pos+=extended ? 16 : 8;
            long n=next-pos;
            switch (key) {
                case "moov": case "trak": case "udta": case "ilst":
                    boxes(pos,next,depth+1,type);
                    break;
                case "meta":
                    require(n>=4);
                    boxes(pos+4,next,depth+1,type);
                    break;
                case "mvhd": {
                    require(n>=20);
                    boolean wide=at(pos,1)[0]==1;
                    require(!wide || n>=32);
                    ByteBuffer b=ByteBuffer.wrap(at(pos+4,wide?28:16));
                    long date=wide ? b.getLong() : (b.getInt()&0xffffffffL);
                    b.position(wide?16:8);
                    long scale=b.getInt()&0xffffffffL;
                    long ticks=wide ? b.getLong() : (b.getInt()&0xffffffffL);
                    if (scale>0 && ticks>0 && (wide || ticks!=0xffffffffL))
                        put("duration",(double)ticks/scale,type);
                    if (date>0 && date<255485232000L)
                        put("created",Instant.ofEpochSecond(date-2082844800L).toString(),type);
                    break;
                }
                case "tkhd": {
                    require(n>=84);
                    int off=at(pos,1)[0]==1 ? 88 : 76;
                    require(n>=off+8);
                    byte[] dims=at(pos+off,8);
                    int w=u16(dims,0), h=u16(dims,4);
                    if (w>0 && h>0) dimensions(w,h); // Audio tracks have zero display size.
                    break;
                }
                case "\251nam": case "\251ART": case "\251cmt": case "\251day": case "desc": case "keyw":
                    if (n>=16) {
                        byte[] data=at(pos,16);
                        long count=u32(data,0);
                        if (!text(data).startsWith("data",4) || count<16 || count>n || u32(data,8)!=1) break;
                        String value=new String(at(pos+16,count-16),UTF_8);
                        if (key.equals("keyw")) keywords(value,type);
                        else put(key.equals("\251nam")?"name":key.equals("\251ART")?"creator":
                                key.equals("\251day")?"created":"annotation",value,type);
                    }
                    break;
            }
            pos=next;
        }
    }

    private long webmNumber(long pos,long n) throws Exception {
        require(n>0 && n<=8);
        long value=0;
        for (byte b : at(pos,n)) value=(value<<8)|(b&255);
        require(value>=0);
        return value;
    }

    private void webm(long pos,long end,int depth) throws Exception {
        require(depth<=6);
        long scale=1000000, width=0, height=0;
        double ticks=0;
        while (pos<end) {
            int idSize=Integer.numberOfLeadingZeros(at(pos,1)[0]&255)-23;
            require(idSize<=4 && idSize<end-pos);
            long id=webmNumber(pos,idSize);
            pos+=idSize;
            int lenSize=Integer.numberOfLeadingZeros(at(pos,1)[0]&255)-23;
            require(lenSize<=8 && lenSize<=end-pos);
            long mask=(1L<<(7*lenSize))-1;
            long n=webmNumber(pos,lenSize)&mask;
            pos+=lenSize;
            if (n==mask) n=end-pos;
            require(n<=end-pos);
            if (id==0x18538067 || id==0x1549a966 || id==0x1654ae6b || id==0xae || id==0xe0)
                webm(pos,pos+n,depth+1); // Segment, Info, Tracks, TrackEntry, Video
            else if (id==0xb0) width=webmNumber(pos,n);
            else if (id==0xba) height=webmNumber(pos,n);
            else if (id==0x2ad7b1) scale=webmNumber(pos,n);
            else if (id==0x7ba9) put("name",new String(at(pos,n),UTF_8),"WebM");
            else if (id==0x4489) {
                require(n==4 || n==8);
                ByteBuffer b=ByteBuffer.wrap(at(pos,n));
                ticks=n==4 ? b.getFloat() : b.getDouble();
                require(Double.isFinite(ticks) && Double.isFinite(ticks*scale) && ticks>=0);
            }
            pos+=n;
        }
        if (width>0 && height>0) dimensions(width,height);
        if (ticks>0 && scale>0) {
            require(Double.isFinite(ticks*scale));
            put("duration",ticks*scale/1e9,"WebM");
        }
    }
}
