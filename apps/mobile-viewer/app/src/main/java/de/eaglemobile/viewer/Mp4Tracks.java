package de.eaglemobile.viewer;

import java.io.IOException;

/** Source policy and a separate check of the tracks actually present in the copy. */
final class Mp4Tracks {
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
