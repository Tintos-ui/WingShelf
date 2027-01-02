package de.eaglemobile.viewer;

import java.io.*;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.HexFormat;

/** Synthetic, already scaled pixels. No media codec or device throughput claims. */
public final class VideoGifBench {
    static final int W=240,H=136;
    static void pattern(int ms,int[] frame){
        int shift=ms/37;
        for(int y=0;y<H;y++)for(int x=0;x<W;x++){
            int rgb=(((x+shift)&255)<<16)|(((y+shift)&255)<<8)|((x+y+shift)&255);
            frame[y*W+x]=0xff000000|((x-shift+2400)%W<17?0xffffff:rgb);
        }
    }
    static String hash(File file)throws Exception{
        MessageDigest md=MessageDigest.getInstance("SHA-256");
        try(InputStream in=new FileInputStream(file)){
            byte[] buf=new byte[16384];
            for(int n;(n=in.read(buf))!=-1;)md.update(buf,0,n);
        }
        return HexFormat.of().formatHex(md.digest());
    }
    public static void main(String[] args)throws Exception{
        File file=Files.createTempFile("bench",".gif").toFile();
        try{
            for(int seconds:new int[]{0,2,60}){
                int duration=seconds==0?6000:seconds*1000;
                for(int mode:new int[]{0,2}){
                    VideoGif.Clip clip=new VideoGif.Clip(duration,0,duration,12,mode);
                    // Independent GIFs from the original 9ced678 encoder.
                    String digest=seconds==0?null:seconds==2
                        ?(mode==0?"3942f149ee3eb8c86dda948a2be8c0d1329bf9fda05fcc9e5305563251cd983a"
                                 :"43c3f846e6cfe6c5d170a111688462ebe97f8d0ee790d9df00ec4bb179230818")
                        :(mode==0?"ecd97fe6b407444b5a77173346fbb394fd16d3ebf8d8045437b6affb0a7e3ef2"
                                 :"64e23a7931ba181248236c69c004d06c32f9c87d53567f82c7f8602a0ba32fd4");
                    for(int n=0;n<(seconds==0?4:5);n++){
                        for(int pass=0;pass<(mode==0?1:2);pass++){
                            boolean reuse=mode==2&&(n+pass)%2==1;
                            VideoGif.Cost cost=new VideoGif.Cost();
                            VideoGif.render(file,clip,W,H,VideoGifBench::pattern,()->false,i->{},0,cost,reuse);
                            String actual=hash(file);
                            if(digest!=null&&!digest.equals(actual))throw new AssertionError("Output changed");
                            digest=actual;
                            if(seconds!=0)System.out.println(seconds+"s mode="+mode+" reuse="+reuse+" "+cost.report()+" sha="+digest);
                        }
                    }
                }
            }
        }finally{Files.deleteIfExists(file.toPath());}
    }
}
