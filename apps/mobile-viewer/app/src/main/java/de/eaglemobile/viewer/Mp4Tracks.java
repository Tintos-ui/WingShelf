package de.eaglemobile.viewer;

import java.io.IOException;

/** Source policy and a separate check of the tracks actually present in the copy. */
final class Mp4Tracks {
    /** Bound both accumulated samples and the finalized file including its index. */
    static final class Budget {
        private final long limit,space;
        private long samples;
        Budget(long limit,long usable,long reserve)throws IOException{
            if(usable<=reserve)throw new IOException("Trim space");
            this.limit=limit;
            space=usable-reserve;
        }
        void add(int size)throws IOException{
            if(size<=0)throw new IOException();
            if(size>limit-samples)throw new IOException("Trim size");
            if(size>space-samples)throw new IOException("Trim space");
            samples+=size;
        }
        void finish(long bytes)throws IOException{
            if(bytes>limit)throw new IOException("Trim size");
            if(bytes>space)throw new IOException("Trim space");
            if(bytes<samples||bytes==0)throw new IOException("Incomplete MP4");
        }
    }

    final int video,audio;
    private final String codec;

    private Mp4Tracks(int video,int audio,String codec){
        this.video=video;
        this.audio=audio;
        this.codec=codec;
    }

    static Mp4Tracks select(boolean removeAudio,String... types)throws IOException{
        int video=-1,audio=-1;
        for(int i=0;i<types.length;i++){
            String type=types[i];
            if(type==null)throw new IOException();
            if(type.startsWith("video/")){
                if(video>=0||!("video/avc".equals(type)||"video/hevc".equals(type)))throw new IOException();
                video=i;
            }else if(!removeAudio&&type.startsWith("audio/")){
                if(audio>=0||!"audio/mp4a-latm".equals(type))throw new IOException("Unsupported audio");
                audio=i;
            }
        }
        if(video<0)throw new IOException();
        return new Mp4Tracks(video,audio,types[video]);
    }

    void verify(String... types)throws IOException{
        Mp4Tracks copy=select(false,types);
        if(types.length!=(audio<0?1:2)||(copy.audio<0)!=(audio<0)||!codec.equals(copy.codec))
            throw new IOException("Unexpected MP4 tracks");
    }
}
