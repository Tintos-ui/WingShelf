package de.eaglemobile.viewer;

import java.io.IOException;

public final class Mp4TracksTest {
    interface Attempt { void run() throws IOException; }
    static void rejected(Attempt action) throws Exception {
        try { action.run(); throw new AssertionError("Invalid track layout accepted"); }
        catch(IOException expected) { }
    }
    public static void main(String[] args)throws Exception{
        long limit=2L<<30;
        Mp4Tracks.Budget budget=new Mp4Tracks.Budget(limit,limit+64,64);
        for(int i=0;i<256;i++)budget.add(8<<20);
        budget.finish(limit);
        rejected(()->budget.add(1));
        rejected(()->budget.finish(limit+1));
        rejected(()->budget.finish(limit-1));
        rejected(()->new Mp4Tracks.Budget(limit,63,64));
        Mp4Tracks.Budget low=new Mp4Tracks.Budget(limit,164,64);
        low.add(90);
        rejected(()->low.add(11));
        rejected(()->low.finish(101));
        rejected(()->low.add(0));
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
