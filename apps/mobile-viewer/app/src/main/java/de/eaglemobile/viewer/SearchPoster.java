package de.eaglemobile.viewer;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

/** Bounds apply before pixel allocation and again before creating the share file. */
final class SearchPoster {
    static final int EDGE=1024;
    static final int BYTES=2*1024*1024;

    static int sample(int width,int height)throws IOException{
        if(width<1||height<1||width>16384||height>16384||(long)width*height>64000000L)
            throw new IOException("Unsupported image dimensions");
        int sample=1;
        while(Math.max(width,height)>EDGE*sample)sample*=2;
        return sample;
    }

    static File write(File cache,byte[] jpeg)throws IOException{
        if(jpeg.length==0||jpeg.length>BYTES)throw new IOException();
        File directory=new File(cache,"search-posters");
        if(!directory.isDirectory()&&!directory.mkdirs())throw new IOException();
        File file=File.createTempFile("poster-",".jpg",directory);
        try{
            Files.write(file.toPath(),jpeg);
            return file;
        }catch(IOException failure){file.delete();throw failure;}
    }

    // Provider grants live only in this process. Remove orphaned copies on restart.
    static void clear(File cache){
        File[] files=new File(cache,"search-posters").listFiles();
        if(files!=null)for(File file:files)
            if(file.getName().startsWith("poster-")&&file.getName().endsWith(".jpg"))file.delete();
    }
}
