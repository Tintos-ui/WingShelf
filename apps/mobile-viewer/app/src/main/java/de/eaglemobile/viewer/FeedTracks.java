package de.eaglemobile.viewer;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;

/** Preserve picker order, dropping revoked or unrelated grants. */
final class FeedTracks {
    static final int LIMIT=64;
    static List<String> append(List<String> saved,List<String> picked){
        LinkedHashSet<String> queue=new LinkedHashSet<>(saved);
        for(String uri:picked){
            if(queue.size()>=LIMIT)break;
            queue.add(uri);
        }
        return new ArrayList<>(queue);
    }

    static List<String> edit(List<String> saved,int index,int delta){
        if(index<0||index>=saved.size()||delta < -1||delta>1||index+delta<0||index+delta>=saved.size())
            throw new IllegalArgumentException("Track unavailable");
        List<String> result=new ArrayList<>(saved);
        if(delta==0)result.remove(index);
        else java.util.Collections.swap(result,index,index+delta);
        return result;
    }

    static List<String> authorized(List<String> selected,Collection<String> grants){
        LinkedHashSet<String> allowed=new LinkedHashSet<>();
        for(String uri:selected){
            if(uri!=null&&uri.startsWith("content://")&&grants.contains(uri))allowed.add(uri);
            if(allowed.size()==LIMIT)break;
        }
        return new ArrayList<>(allowed);
    }
}
