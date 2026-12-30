package de.eaglemobile.viewer;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;

/** Preserve picker order, dropping revoked or unrelated grants. */
final class FeedTracks {
    static final int LIMIT=64;
    static List<String> authorized(List<String> selected,Collection<String> grants){
        LinkedHashSet<String> allowed=new LinkedHashSet<>();
        for(String uri:selected){
            if(uri!=null&&uri.startsWith("content://")&&grants.contains(uri))allowed.add(uri);
            if(allowed.size()==LIMIT)break;
        }
        return new ArrayList<>(allowed);
    }
}
