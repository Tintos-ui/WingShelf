package de.eaglemobile.viewer;

import java.io.*;
import java.util.*;
import java.nio.charset.StandardCharsets;

/** Separate local storage from preview, decoding and the opt-in upload protocol. */
final class MediaFormats {
    static final String BINARY = "application/octet-stream";
    private static final Map<String,String> TYPES = new HashMap<>();
    static {
        TYPES.put("jpg","image/jpeg"); TYPES.put("jpeg","image/jpeg");
        TYPES.put("ico","image/x-icon");
        for (String key : Arrays.asList("png","gif","webp","avif","bmp")) TYPES.put(key,"image/"+key);
        TYPES.put("mp4","video/mp4"); TYPES.put("m4v","video/mp4");
        TYPES.put("webm","video/webm"); TYPES.put("mov","video/quicktime");
        TYPES.put("ogv","video/ogg"); TYPES.put("mkv","video/x-matroska");
        TYPES.put("avi","video/x-msvideo"); TYPES.put("flv","video/x-flv");
        TYPES.put("3gp","video/3gpp"); TYPES.put("3g2","video/3gpp2");
    }
    static String mime(String ext) throws IOException {
        if (!ext.matches("[a-z0-9]{1,24}")) throw new IOException("Invalid file extension.");
        return TYPES.getOrDefault(ext,BINARY);
    }
    static boolean accepts(String mime) { return TYPES.containsValue(mime) || BINARY.equals(mime); }
    private static boolean movie(String ext) {
        return "mp4".equals(ext) || "mov".equals(ext) || "m4v".equals(ext);
    }
    static boolean compatible(String ext,String declared) throws IOException {
        String actual = mime(ext);
        return declared.isEmpty() || declared.equals("*/*") || declared.equals(BINARY) || declared.equals(actual)
                || declared.equals(actual.split("/")[0]+"/*")
                || movie(ext) && Arrays.asList("video/mp4","video/quicktime","video/x-m4v").contains(declared)
                || ext.equals("mkv") && declared.equals("video/mkv")
                || ext.equals("avi") && declared.equals("video/avi")
                || ext.equals("ico") && declared.equals("image/vnd.microsoft.icon")
                || ext.equals("jpg") && declared.equals("image/jpg")
                || ext.equals("ogv") && declared.equals("application/ogg");
    }
    static String local(File file, String name, String declared) throws Exception {
        String suffix = name==null?"":name.substring(name.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
        if (name==null || name.lastIndexOf('.')<1 || !suffix.matches("[a-z0-9]{1,24}")) suffix="bin";
        String actual;
        try {
            actual=ImportQueue.format(file,declared);
        } catch (IOException failure) {
            // A broken known media file is never silently downgraded to an attachment.
            if (TYPES.containsKey(suffix) || (declared!=null && TYPES.containsValue(declared))) throw failure;
            return suffix;
        }
        verifyIncoming(file,actual);
        return movie(actual)&&movie(suffix)?suffix:actual;
    }

    // Keep historical backup identification separate from new import admission.
    static void verifyIncoming(File file,String ext)throws IOException{
        if("webm".equals(ext)||"mkv".equals(ext))MatroskaInput.verify(file,ext);
    }

    static boolean matches(File file,String ext) throws Exception {
        if (BINARY.equals(mime(ext))) return true;
        String detected=ImportQueue.format(file,mime(ext));
        return ext.equals(detected) || (ext.equals("jpeg")&&detected.equals("jpg"))
                || (movie(ext)&&movie(detected));
    }
    // Walk only top-level boxes. Payload size, extended offsets and fragmented files
    // are checked without reading large media samples or claiming decoder support.
    static void verifyMovie(File file) throws IOException {
        try (RandomAccessFile in=new RandomAccessFile(file,"r")) {
            long length=in.length(),pos=0;
            boolean movie=false, data=false;
            for (int n=0; pos<length; n++) {
                if (n>=65536 || length-pos<8) throw new IOException("Incomplete video box header.");
                in.seek(pos);
                long size=Integer.toUnsignedLong(in.readInt());
                int type=in.readInt(),header=8;
                if (size==1) {
                    if (length-pos<16) throw new IOException("Incomplete video box header.");
                    size=in.readLong();header=16;
                } else if (size==0) size=length-pos;
                if (size<header || size>length-pos) throw new IOException("Incomplete video. Check or download the original again.");
                if (type==0x6d6f6f76 && size>=header+8) movie=true; // moov
                if (type==0x6d646174 && size>header) data=true; // mdat
                pos+=size;
            }
            if (!movie || !data) throw new IOException("The video is missing its index or media data.");
        }
    }
    static String other(byte[] head,long size) throws IOException {
        String h=new String(head, StandardCharsets.ISO_8859_1);
        // Classic QuickTime movies may predate the ftyp atom. The full top-level
        // box check runs on these signatures before a file can be accepted.
        if (size>=16 && Arrays.asList("wide","moov","mdat").contains(h.substring(4,8))) return "mov";
        if (size>=16 && h.startsWith("ftyp",4)) {
            String brand=h.substring(8,12);
            if (brand.equals("qt  ")) return "mov";
            if (brand.startsWith("3gp")||brand.startsWith("3gr")) return "3gp";
            if (brand.startsWith("3g2")) return "3g2";
            if (brand.equals("avif")||brand.equals("avis")) return "avif";
            if (brand.matches("iso[0-9]|av01|hvc1|hev1|mp41|mp42|XAVC|M4VH|M4VP")) return "mp4";
        }
        if (size>=16 && h.startsWith("\032\105\337\243") && h.contains("matroska")) return "mkv";
        if (size>=24 && h.startsWith("RIFF") && h.startsWith("AVI ",8)) return "avi";
        if (size>=13 && h.startsWith("FLV\001")) return "flv";
        if (size>=28 && h.startsWith("OggS\000") && h.contains("theora")) return "ogv";
        if (size>=26 && h.startsWith("BM")) return "bmp";
        if (size>=22 && h.startsWith("\000\000\001\000")) return "ico";
        throw new IOException("Unsupported or incomplete media. Check the original file.");
    }
}
