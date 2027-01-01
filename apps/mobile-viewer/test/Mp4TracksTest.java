package de.eaglemobile.viewer;

import java.io.IOException;

public final class Mp4TracksTest {
    interface Attempt { void run() throws IOException; }
    static void rejected(Attempt action) throws Exception {
        try { action.run(); throw new AssertionError("Invalid track layout accepted"); }
        catch(IOException expected) { }
    }
    public static void main(String[] args)throws Exception{
        String avc="video/avc",hevc="video/hevc",aac="audio/mp4a-latm";
        Mp4Tracks keep=Mp4Tracks.select(false,aac,avc,"text/vtt");
        assert keep.video==1 && keep.audio==0;
        keep.verify(avc,aac);
        rejected(()->keep.verify(avc));
        rejected(()->keep.verify(hevc,aac));
        Mp4Tracks silent=Mp4Tracks.select(true,aac,avc);
        assert silent.video==1 && silent.audio==-1;
        silent.verify(avc);
        rejected(()->silent.verify(avc,aac));
        rejected(()->silent.verify(avc,"text/vtt"));
        rejected(()->Mp4Tracks.select(false,avc,aac,aac));
        rejected(()->Mp4Tracks.select(false,avc,"audio/opus"));
        Mp4Tracks.select(true,hevc,"audio/opus",aac).verify(hevc);
        Mp4Tracks.select(false,hevc).verify(hevc);
        rejected(()->Mp4Tracks.select(true,avc,hevc));
        rejected(()->Mp4Tracks.select(true,"video/x-vnd.on2.vp9"));
        rejected(()->Mp4Tracks.select(true,aac));
        rejected(()->Mp4Tracks.select(false,avc,null));
    }
}
