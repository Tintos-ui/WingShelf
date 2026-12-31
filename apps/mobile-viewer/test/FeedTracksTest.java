package de.eaglemobile.viewer;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class FeedTracksTest {
    public static void main(String[] args){
        List<String> picked=Arrays.asList("content://music/a","file:///other","content://music/b",
                "https://example.invalid/track","content://music/a","content://music/c");
        List<String> grants=Arrays.asList("content://music/a","content://music/c","file:///other",
                "https://example.invalid/track","content://other/id");
        String a="content://music/a",b="content://music/b",c="content://music/c";
        List<String> pair=Arrays.asList(a,b);
        assert FeedTracks.append(pair,Arrays.asList(b,c,c)).equals(Arrays.asList(a,b,c));
        assert FeedTracks.edit(pair,1,-1).equals(Arrays.asList(b,a));
        assert FeedTracks.edit(pair,0,1).equals(Arrays.asList(b,a));
        assert FeedTracks.edit(pair,1,0).equals(Collections.singletonList(a));
        assert pair.equals(Arrays.asList(a,b));
        for(int[] bounds:new int[][]{{-1,0},{0,-1},{1,1},{2,0},{1,2}}){
            try{FeedTracks.edit(pair,bounds[0],bounds[1]);throw new AssertionError();}
            catch(IllegalArgumentException expected){}
        }
        List<String> queue=new java.util.ArrayList<>();
        for(int i=0;i<64;i++)queue.add("content://music/"+i);
        assert FeedTracks.append(queue,Collections.singletonList(a)).equals(queue);
        for(int i=0;i<5000;i++){
            int pos=i%63;
            queue=FeedTracks.edit(FeedTracks.edit(queue,pos,1),pos+1,-1);
        }
        assert queue.size()==64&&queue.get(0).equals("content://music/0");
        List<String> accepted=FeedTracks.authorized(picked,grants);
        if(!accepted.equals(Arrays.asList("content://music/a","content://music/c")))throw new AssertionError(accepted);
        if(!FeedTracks.authorized(picked,Collections.emptyList()).isEmpty())throw new AssertionError();
        if(FeedTracks.authorized(Collections.singletonList("content://music/a"),grants).size()!=1)
            throw new AssertionError();
    }
}
