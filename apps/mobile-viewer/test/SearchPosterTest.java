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
