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

    // -1 replaces the whole queue. A single-slot repair must not reorder other tracks.
    static List<String> replacement(List<String> saved,int slot,List<String> picked,Collection<String> grants){
        if(picked.isEmpty()||!authorized(picked,grants).equals(picked))
            throw new IllegalArgumentException("Choose distinct files with lasting read access.");
        if(slot==-1)return new ArrayList<>(picked);
        if(slot<0||slot>=saved.size()||picked.size()!=1)
            throw new IllegalArgumentException("Choose one file for this position.");
        int existing=saved.indexOf(picked.get(0));
        if(existing>=0&&existing!=slot)
            throw new IllegalArgumentException("That file is already in this playlist.");
        List<String> result=new ArrayList<>(saved);
        result.set(slot,picked.get(0));
        return result;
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
