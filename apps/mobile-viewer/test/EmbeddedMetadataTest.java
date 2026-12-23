package de.eaglemobile.viewer;

import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.Arrays;
import java.util.zip.CRC32;
import org.json.*;
import static java.nio.charset.StandardCharsets.*;

/** Real media plus synthetic packets. Never use a user's originals as fixtures. */
public final class EmbeddedMetadataTest {
    private static Path file;
    private static final String XMP = "http://ns.adobe.com/xap/1.0/\0";
    private static final String XML =
            "<x:xmpmeta xmlns:x='adobe:ns:meta/'><rdf:RDF xmlns:rdf='http://www.w3.org/1999/02/22-rdf-syntax-ns#'>"+
            "<rdf:Description xmlns:dc='http://purl.org/dc/elements/1.1/' xmlns:exif='http://ns.adobe.com/exif/1.0/'"+
            " exif:GPSLatitude='hidden-coordinate' dc:source='https://example.org/study'>"+
            "<dc:title><rdf:Alt><rdf:li xml:lang='x-default'>Summit &amp; sky</rdf:li></rdf:Alt></dc:title>"+
            "<dc:description>Cloudless sky</dc:description><dc:subject><rdf:Bag><rdf:li>Alps</rdf:li>"+
            "<rdf:li>été</rdf:li></rdf:Bag></dc:subject><exif:GPSLongitude>hidden-coordinate</exif:GPSLongitude>"+
            "</rdf:Description></rdf:RDF></x:xmpmeta>";

    private static byte[] fixture(String name) throws Exception {
        return Files.readAllBytes(Paths.get("plugins/mobile-connect/viewer/test/fixtures",name));
    }
    private static byte[] join(byte[]... parts) throws Exception {
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        for (byte[] part:parts) out.write(part);
        return out.toByteArray();
    }
    private static byte[] raw(String s) { return s.getBytes(ISO_8859_1); }
    private static byte[] number(int x) { return ByteBuffer.allocate(4).putInt(x).array(); }
    private static byte[] segment(int kind,byte[] content) throws Exception {
        return join(ByteBuffer.allocate(4).putShort((short)kind).putShort((short)(content.length+2)).array(),content);
    }
    private static byte[] jpeg(byte[]... packets) throws Exception {
        byte[] base=fixture("mountain.jpg");
        return join(raw("\377\330"),join(packets),Arrays.copyOfRange(base,2,base.length));
    }
    private static byte[] exif(ByteOrder order) throws Exception {
        ByteBuffer b=ByteBuffer.allocate(100).order(order);
        b.putShort((short)(order==ByteOrder.LITTLE_ENDIAN?0x4949:0x4d4d)).putShort((short)42).putInt(8);
        b.putShort((short)3);
        b.putShort((short)0x013b).putShort((short)2).putInt(6).putInt(69);
        b.putShort((short)0x8769).putShort((short)4).putInt(1).putInt(50);
        b.putShort((short)0x8825).putShort((short)4).putInt(1).putInt(Integer.MAX_VALUE);
        b.putInt(0).putShort((short)1);
        b.putShort((short)0x9003).putShort((short)2).putInt(20).putInt(75);
        b.position(69); b.put(raw("Anita\0002026:03:21 17:00:00\0"));
        return join(raw("Exif\0\0"),b.array());
    }
    private static byte[] iptc() throws Exception {
        byte[] data=raw("\034\002\031\000\004Peak\034\002\170\000\004Hike");
        return segment(0xffed,join(raw("Photoshop 3.0\0008BIM\004\004\000\000"),number(data.length),data,new byte[data.length&1]));
    }
    private static byte[] chunk(String name,byte[] bytes) throws Exception {
        CRC32 crc=new CRC32();
        crc.update(raw(name));crc.update(bytes);
        return join(number(bytes.length),raw(name),bytes,number((int)crc.getValue()));
    }
    private static JSONObject inspect(byte[] bytes,String name,String status) throws Exception {
        Files.write(file,bytes);
        JSONObject result=EmbeddedMetadata.inspect(file.toFile(),name);
        assert result.getString("status").equals(status) : result;
        assert Arrays.equals(bytes,Files.readAllBytes(file)) : "Modified original";
        assert !result.toString().contains("hidden-coordinate") : result;
        if (status.equals("ok")) {
            assert result.getJSONObject("values").getLong("bytes")==bytes.length;
            assert result.getJSONObject("sources").getString("bytes").equals("File");
        }
        return result;
    }
    private static void photos() throws Exception {
        byte[] xmp=segment(0xffe1,(XMP+XML).getBytes(UTF_8));
        for (ByteOrder order:new ByteOrder[]{ByteOrder.LITTLE_ENDIAN,ByteOrder.BIG_ENDIAN}) {
            byte[] exif=segment(0xffe1,exif(order));
            JSONObject photo=inspect(jpeg(exif,iptc()),"camera.jpg","ok");
            JSONObject fields=photo.getJSONObject("values"), sources=photo.getJSONObject("sources");
            assert fields.getInt("width")==480 && fields.getInt("height")==640;
            assert fields.getString("creator").equals("Anita") && sources.getString("creator").equals("EXIF");
            assert fields.getString("created").equals("2026:03:21 17:00:00");
            assert fields.getJSONArray("tags").getString(0).equals("Peak") && sources.getString("tags").equals("IPTC");
            assert fields.getString("annotation").equals("Hike");
            photo=inspect(jpeg(xmp,iptc(),exif),"opaque.bin","ok");
            fields=photo.getJSONObject("values");
            assert fields.getString("name").equals("Summit & sky");
            assert fields.getString("annotation").equals("Cloudless sky");
            assert fields.getString("url").equals("https://example.org/study");
            assert fields.getJSONArray("tags").toString().equals("[\"Alps\",\"été\"]");
            assert photo.getJSONObject("sources").getString("annotation").equals("XMP");
            assert photo.getJSONObject("sources").getString("created").equals("EXIF");
        }
        JSONObject plain=inspect(fixture("mountain.jpg"),"plain.jpg","ok").getJSONObject("values");
        assert plain.length()==4 && !plain.has("name") && !plain.has("creator");
        byte[] png=join(raw("\211PNG\r\n\032\n"),chunk("IHDR",join(number(2),number(3),raw("\010\002\0\0\0"))),
                chunk("tEXt",raw("Author\0Dee")),chunk("iTXt",("XML:com.adobe.xmp\0\0\0\0\0"+XML).getBytes(UTF_8)),
                chunk("IEND",new byte[0]));
        JSONObject image=inspect(png,"img.png","ok").getJSONObject("values");
        assert image.getInt("height")==3 && image.getString("creator").equals("Dee");
        assert image.getString("name").equals("Summit & sky");
        byte[] webp=raw("WEBPVP8X\012\0\0\0\0\0\0\0\017\0\0\011\0\0");
        JSONObject dims=inspect(join(raw("RIFF\026\0\0\0"),webp),"img.webp","ok").getJSONObject("values");
        assert dims.getInt("width")==16 && dims.getInt("height")==10;
    }

    private static void motion() throws Exception {
        JSONObject gif=inspect(fixture("motion.gif"),"clip.gif","ok").getJSONObject("values");
        assert gif.getInt("width")==320 && gif.getInt("height")==220 && gif.getDouble("duration")==1.2;
        JSONObject mp4=inspect(fixture("clip.mp4"),"clip.mp4","ok").getJSONObject("values");
        assert mp4.getInt("width")==320 && mp4.getInt("height")==240 && mp4.getDouble("duration")==2;
        byte[] ebml=raw("\032\105\337\243\207\102\202\204webm\030\123\200\147\377");
        byte[] info=join(raw("\025\111\251\146\207\104\211\204"),number(Float.floatToIntBits(1500)));
        byte[] tracks=raw("\026\124\256\153\212\256\210\340\206\260\201\100\272\201\060");
        JSONObject webm=inspect(join(ebml,info,tracks),"clip.webm","ok").getJSONObject("values");
        assert webm.getInt("width")==64 && webm.getInt("height")==48 && webm.getDouble("duration")==1.5;
    }

    private static void invalid() throws Exception {
        assert EmbeddedMetadata.inspect(null,null).getString("status").equals("unavailable");
        assert EmbeddedMetadata.inspect(file.resolveSibling("missing").toFile(),"x.jpg").getJSONObject("values").length()==0;
        inspect(raw("not media"),"other.bin","unsupported");
        inspect(raw("\377\330\377\341\377\377"),"broken.jpg","malformed");
        inspect(raw("GIF89a"),"broken.gif","malformed");
        inspect(raw("\000\000\000\020ftypisom\0\0\0\0\377\377\377\377moov"),"broken.mp4","malformed");
        byte[] corrupt=exif(ByteOrder.BIG_ENDIAN);
        ByteBuffer.wrap(corrupt).putInt(10,Integer.MAX_VALUE);
        inspect(jpeg(segment(0xffe1,corrupt)),"corrupt.jpg","malformed");
        String entity="<!DOCTYPE x [<!ENTITY leak SYSTEM 'file:///does-not-exist'>]><x>&leak;</x>";
        for (String invalid:new String[]{entity,"<x>","<x>".repeat(10000)}) {
            JSONObject data=inspect(jpeg(segment(0xffe1,raw(XMP+invalid))),"bad.jpg","malformed");
            assert data.getJSONObject("values").length()==0;
        }
        byte[] url=segment(0xffe1,(XMP+XML.replace("https://example.org/study","javascript:alert(1)")).getBytes(UTF_8));
        assert !inspect(jpeg(url),"url.jpg","ok").getJSONObject("values").has("url");
        // The TIFF directory repeats offsets into one value. A file-byte limit alone would miss this.
        ByteBuffer repeated=ByteBuffer.allocate(10000);
        repeated.putShort((short)0x4d4d).putShort((short)42).putInt(8).putShort((short)50);
        for (int i=0;i<50;i++) repeated.putShort((short)0x013b).putShort((short)2).putInt(8192).putInt(1024);
        inspect(jpeg(segment(0xffe1,join(raw("Exif\0\0"),repeated.array()))),"overlap.jpg","partial");
        byte[] packet=segment(0xffe2,new byte[60000]);
        byte[][] packets=new byte[20][];
        Arrays.fill(packets,packet);
        inspect(jpeg(packets),"skipped.jpg","ok"); // Unknown APP2 bodies are skipped.
        Arrays.fill(packets,segment(0xffe1,new byte[60000]));
        inspect(jpeg(packets),"limit.jpg","partial");
    }

    public static void main(String[] args) throws Exception {
        file=Files.createTempFile("metadata-original",".bin");
        try { photos(); motion(); invalid(); }
        finally { Files.deleteIfExists(file); }
        System.out.println("EmbeddedMetadataTest passed");
    }
}
