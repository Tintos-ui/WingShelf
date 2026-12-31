package de.eaglemobile.viewer;

import java.io.IOException;
import java.io.File;
import java.nio.file.Files;

public final class SearchPosterTest {
    public static void main(String[] args)throws Exception{
        assert SearchPoster.sample(640,400)==1;
        assert SearchPoster.sample(4096,3072)==4;
        assert SearchPoster.sample(1025,512)==2;
        for(int[] size:new int[][]{{0,4},{1,-1},{20000,20000},{Integer.MAX_VALUE,1}}){
            try{SearchPoster.sample(size[0],size[1]);throw new AssertionError("Unbounded source");}
            catch(IOException expected){}
        }
        java.io.ByteArrayOutputStream output=new java.io.ByteArrayOutputStream();
        VideoGif gif=new VideoGif(output,8,8);
        int[] pixels=new int[64];
        gif.frame(pixels,30);
        java.util.Arrays.fill(pixels,0xffff0000);
        gif.frame(pixels,7);
        gif.finish();
        byte[] raw=output.toByteArray();
        GifFrames index=new GifFrames(raw);
        assert index.frames.size()==2&&index.width==8&&index.height==8;
        byte[] second=index.single(1);
        assert new GifFrames(second).frames.size()==1;
        assert !java.util.Arrays.equals(second,index.single(0));
        for(int cut=0;cut<raw.length;cut++){
            try{new GifFrames(java.util.Arrays.copyOf(raw,cut));throw new AssertionError("Truncated GIF");}
            catch(IOException expected){}
        }
        byte[] global=new byte[second.length+6];
        System.arraycopy(second,0,global,0,13);
        global[10]=(byte)128;
        global[13]=17;global[14]=34;global[15]=51;
        System.arraycopy(second,13,global,19,second.length-13);
        GifFrames colored=new GifFrames(global);
        assert colored.background(colored.frames.get(0))==0xff112233;
        global[22]|=1;
        GifFrames clear=new GifFrames(global);
        assert clear.background(clear.frames.get(0))==0xffffffff;
        byte[] patch=second.clone();
        patch[16]=12;patch[22]=1;patch[26]=7;
        GifFrames.Frame part=new GifFrames(patch).frames.get(0);
        assert part.x==1&&part.width==7&&part.disposal==3;
        patch[22]=2;
        for(byte[] bad:new byte[][]{patch,new byte[32],new byte[GifFrames.BYTES+1]}){
            try{new GifFrames(bad);throw new AssertionError("Invalid bounds");}
            catch(IOException expected){}
        }
        File root=Files.createTempDirectory("poster-test").toFile();
        File unrelated=new File(root,"other.jpg");
        try{
            Files.write(unrelated.toPath(),new byte[]{1});
            File poster=SearchPoster.write(root,new byte[]{1,2,3});
            assert poster.length()==3;
            SearchPoster.clear(root);
            assert !poster.exists()&&unrelated.exists();
        }finally{
            unrelated.delete();
            new File(root,"search-posters").delete();
            root.delete();
        }
    }
}
