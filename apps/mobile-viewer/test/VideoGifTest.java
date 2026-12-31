package de.eaglemobile.viewer;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Random;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import org.w3c.dom.Node;

public final class VideoGifTest {
    private static void invalid(Runnable r){
        try{r.run();throw new AssertionError("Invalid trim accepted");}
        catch(IllegalArgumentException expected){}
    }
    public static void main(String[] args)throws Exception {
        for(int length:new int[]{100,125,513,2000,11999,12000,30000,60000}){
            for(int fps:new int[]{6,10,12}){
                int end=Integer.MAX_VALUE,start=end-length;
                VideoGif.Clip normal=new VideoGif.Clip(end,start,end,fps);
                VideoGif.Clip reverse=new VideoGif.Clip(end,start,end,fps,1);
                VideoGif.Clip bounce=new VideoGif.Clip(end,start,end,fps,2);
                assert bounce.count<=720&&bounce.count%2==0;
                assert bounce.timeMs(0)==start&&bounce.timeMs(bounce.count/2)==normal.timeMs(normal.count-1);
                for(int i=0;i<normal.count;i++)assert reverse.timeMs(i)==normal.timeMs(normal.count-1-i);
                int total=0;
                for(int i=0;i<bounce.count;i++){
                    assert bounce.timeMs(i)>=start&&bounce.timeMs(i)<end;
                    if(i>0)assert bounce.timeMs(i)==bounce.timeMs(bounce.count-i);
                    assert bounce.delayCs(i)>=2;
                    total+=bounce.delayCs(i);
                }
                assert total==Math.round(length/10f);
            }
        }
        // Synthetic 25 fps cut. Nearest-frame retrieval at 999 ms would flash the next shot.
        VideoGif.Clip cut=new VideoGif.Clip(2000,0,1000,12,2);
        for(int i=0;i<cut.count;i++){
            int nearest=(cut.timeMs(i)+20)/40;
            assert nearest<25;
        }
        invalid(()->new VideoGif.Clip(3000,0,2000,10,3));
        invalid(()->new VideoGif.Clip(7500,-1,50,12));
        invalid(()->new VideoGif.Clip(61000,0,60001,12));
        VideoGif.Clip longer=new VideoGif.Clip(14000,1000,13000,12);
        assert longer.count==144;
        ByteArrayOutputStream encoded=new ByteArrayOutputStream();
        VideoGif loop=new VideoGif(encoded,1,1);
        for(int i=0;i<longer.count;i++)loop.frame(new int[]{0xff000000+i},longer.delayCs(i));
        loop.finish();
        ImageReader animation=ImageIO.getImageReadersByFormatName("gif").next();
        try(ImageInputStream in=ImageIO.createImageInputStream(new ByteArrayInputStream(encoded.toByteArray()))){
            animation.setInput(in);
            assert animation.getNumImages(true)==144;
            int total=0;
            for(int i=0;i<144;i++){
                Node control=animation.getImageMetadata(i).getAsTree("javax_imageio_gif_image_1.0").getFirstChild();
                while(control!=null&&!"GraphicControlExtension".equals(control.getNodeName()))control=control.getNextSibling();
                total+=Integer.parseInt(control.getAttributes().getNamedItem("delayTime").getNodeValue());
            }
            assert total==1200;
        }finally{animation.dispose();}
        for(int duration:new int[]{30000,60000}){
            VideoGif.Clip stress=new VideoGif.Clip(duration,0,duration,12);
            assert stress.count==duration*12/1000;
            ByteArrayOutputStream output=new ByteArrayOutputStream();
            VideoGif stream=new VideoGif(output,48,32);
            int[] row=new int[48*32];
            for(int i=0;i<stress.count;i++){
                java.util.Arrays.fill(row,0xff000000|(i%256)*0x10101);
                stream.frame(row,stress.delayCs(i));
            }
            stream.finish();
            ImageReader independent=ImageIO.getImageReadersByFormatName("gif").next();
            try(ImageInputStream input=ImageIO.createImageInputStream(new ByteArrayInputStream(output.toByteArray()))){
                independent.setInput(input);
                assert independent.getNumImages(true)==stress.count;
                int elapsed=0;
                for(int i=0;i<stress.count;i++){
                    Node control=independent.getImageMetadata(i).getAsTree("javax_imageio_gif_image_1.0").getFirstChild();
                    while(control!=null&&!"GraphicControlExtension".equals(control.getNodeName()))control=control.getNextSibling();
                    elapsed+=Integer.parseInt(control.getAttributes().getNamedItem("delayTime").getNodeValue());
                }
                assert elapsed*10==duration;
                assert independent.read(stress.count-1).getWidth()==48;
            }finally{independent.dispose();}
        }
        invalid(()->new VideoGif.Clip(7500,7000,7501,12));
        invalid(()->new VideoGif.Clip(7500,0,300,13));
        invalid(()->new VideoGif.Clip(7500,25,100,6));
        VideoGif.Clip clip=new VideoGif.Clip(9000,2000,8000,12);
        assert clip.count==72;
        int delay=0;
        for(int i=0;i<clip.count;i++){
            assert clip.timeMs(i)>=2000 && clip.timeMs(i)<8000;
            assert clip.timeMs(i)<clip.timeMs(i+1);
            delay+=clip.delayCs(i);
        }
        assert delay==600;
        int w=317,h=189;
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        VideoGif writer=new VideoGif(bytes,w,h);
        // Random indices exercise LZW width transitions and several dictionary resets.
        Random random=new Random(104747);
        int[] indexed=new int[w*h],flat=new int[w*h],photo=new int[w*h];
        for(int i=0;i<indexed.length;i++){
            int v=random.nextInt(256);
            indexed[i]=0xff000000|((v>>>5)*32<<16)|(((v>>>2)&7)*32<<8)|((v&3)*64);
            flat[i]=0xffc7d173;
            photo[i]=random.nextInt()|0xff000000;
        }
        writer.frame(flat,8);
        writer.frame(indexed,9);
        writer.frame(photo,8);
        writer.finish();
        byte[] gif=bytes.toByteArray();
        assert gif[gif.length-1]==0x3b;
        ImageReader reader=ImageIO.getImageReadersByFormatName("gif").next();
        try(ImageInputStream in=ImageIO.createImageInputStream(new ByteArrayInputStream(gif))){
            reader.setInput(in);
            assert reader.getNumImages(true)==3;
            for(int i=0;i<3;i++){
                BufferedImage decoded=reader.read(i);
                assert decoded.getWidth()==w&&decoded.getHeight()==h;
                int[] out=decoded.getRGB(0,0,w,h,null,0,w);
                if(i==0)assert java.util.Arrays.equals(out,flat);
                if(i==1)assert java.util.Arrays.equals(out,indexed);
                if(i==2){
                    long error=0;
                    for(int j=0;j<out.length;j++)for(int k=0;k<24;k+=8)
                        error+=Math.abs(((out[j]>>>k)&255)-((photo[j]>>>k)&255));
                    assert error/(double)(3*out.length)<16;
                }
                Node group=reader.getImageMetadata(i).getAsTree("javax_imageio_gif_image_1.0");
                Node control=group.getFirstChild();
                while(control!=null&&!"GraphicControlExtension".equals(control.getNodeName()))control=control.getNextSibling();
                assert control!=null;
                assert (i==1?"9":"8").equals(control.getAttributes().getNamedItem("delayTime").getNodeValue());
            }
        }finally{reader.dispose();}
        // Tiny frames, deterministic output, malformed bitmap and invalid state.
        VideoGif tiny=new VideoGif(new ByteArrayOutputStream(),1,1);
        try{tiny.frame(new int[0],10);throw new AssertionError();}catch(IllegalArgumentException expected){}
        tiny.frame(new int[]{0xff00ff00},10);tiny.finish();
        try{tiny.finish();throw new AssertionError();}catch(IllegalStateException expected){}
    }
}
