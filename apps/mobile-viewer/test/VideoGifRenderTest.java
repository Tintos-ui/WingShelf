package de.eaglemobile.viewer;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import javax.imageio.*;
import javax.imageio.stream.ImageInputStream;

public final class VideoGifRenderTest {
    static void fill(int ms,int[] pixels){
        Random random=new Random(ms);
        for(int i=0;i<pixels.length;i++)pixels[i]=0xff000000|random.nextInt(1<<24);
    }
    public static void main(String[] args)throws Exception{
        File file=Files.createTempFile("render",".gif").toFile();
        try{
            // Frozen from 9ced678. High entropy forces repeated LZW resets and signed packed keys.
            try(OutputStream out=new BufferedOutputStream(new FileOutputStream(file))){
                VideoGif gif=new VideoGif(out,480,480);
                int[] p=new int[480*480];
                for(int i=0;i<5;i++){
                    fill(i*55,p);
                    gif.frame(p,10+i);
                }
                gif.finish();
            }
            byte[] sha=java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file.toPath()));
            assert HexFormat.of().formatHex(sha).equals("9aff2b20a5e2a05e534a1e2ddb09b584516a4f2637d0ab42e400f6c943dbc040");
            for(int length:new int[]{100,513,2037,60000})for(int mode=0;mode<3;mode++){
                VideoGif.Clip clip=new VideoGif.Clip(length+97,97,length+97,12,mode);
                int w=length==60000?4:200,h=length==60000?3:140;
                ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                VideoGif reference=new VideoGif(bytes,w,h);
                int[] original=new int[w*h];
                for(int i=0;i<clip.count;i++){
                    fill(clip.timeMs(i),original);
                    reference.frame(original,clip.delayCs(i));
                }
                reference.finish();
                int[] calls={0},done={0};
                VideoGif.Cost cost=new VideoGif.Cost();
                VideoGif.render(file,clip,w,h,(ms,p)->{
                    assert ms==clip.timeMs(calls[0]++);
                    fill(ms,p);
                },()->false,n->{assert ++done[0]==n;},0,cost,true);
                int unique=mode==2?clip.count/2+1:clip.count;
                assert calls[0]==unique&&done[0]==clip.count&&cost.reused==clip.count-unique;
                assert Arrays.equals(bytes.toByteArray(),Files.readAllBytes(file.toPath()));
                assert cost.bytes==file.length()&&cost.quantize>0&&cost.lzw>0&&cost.output>0;
                if(length==2037&&mode==2){
                    ImageReader gif=ImageIO.getImageReadersByFormatName("gif").next();
                    try(ImageInputStream input=ImageIO.createImageInputStream(file)){
                        gif.setInput(input);
                        assert gif.getNumImages(true)==clip.count;
                        for(int i=1;i<clip.count/2;i++)
                            assert Arrays.equals(gif.read(i).getRGB(0,0,w,h,null,0,w),
                                gif.read(clip.count-i).getRGB(0,0,w,h,null,0,w));
                    }finally{gif.dispose();}
                }
            }
            VideoGif.Clip loop=new VideoGif.Clip(2000,0,2000,12,2);
            // Stop mid-copy, after the first 16 KiB of the return leg.
            int[] polls={0},finished={0};
            try{
                VideoGif.render(file,loop,240,180,VideoGifRenderTest::fill,
                    ()->finished[0]==13&&++polls[0]==4,n->finished[0]=n,0,null,true);
                throw new AssertionError();
            }catch(InterruptedIOException expected){assert !file.exists()&&finished[0]==13;}
            for(int stop:new int[]{0,3,14,24}){
                int[] done={0};
                try{
                    VideoGif.render(file,loop,160,120,VideoGifRenderTest::fill,()->done[0]>=stop,
                            n->done[0]=n,0,null,true);
                    throw new AssertionError();
                }catch(InterruptedIOException expected){assert !file.exists()&&done[0]==stop;}
            }
            try{
                VideoGif.render(file,loop,160,120,VideoGifRenderTest::fill,()->false,n->{},Long.MAX_VALUE,null,true);
                throw new AssertionError();
            }catch(IOException expected){assert !file.exists()&&"GIF space".equals(expected.getMessage());}
            try{
                VideoGif.render(file,loop,160,120,(ms,p)->{throw new IOException("fixture");},()->false,n->{},0,null,true);
                throw new AssertionError();
            }catch(IOException expected){assert !file.exists()&&"fixture".equals(expected.getMessage());}
        }finally{Files.deleteIfExists(file.toPath());}
    }
}
