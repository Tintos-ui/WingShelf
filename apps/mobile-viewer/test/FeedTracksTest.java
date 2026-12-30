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
        List<String> accepted=FeedTracks.authorized(picked,grants);
        if(!accepted.equals(Arrays.asList("content://music/a","content://music/c")))throw new AssertionError(accepted);
        if(!FeedTracks.authorized(picked,Collections.emptyList()).isEmpty())throw new AssertionError();
        if(FeedTracks.authorized(Collections.singletonList("content://music/a"),grants).size()!=1)
            throw new AssertionError();
    }
}
