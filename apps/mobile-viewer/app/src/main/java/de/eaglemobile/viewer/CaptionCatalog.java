package de.eaglemobile.viewer;

import java.util.*;
import java.io.*;
import org.json.*;
import static de.eaglemobile.viewer.VectorIndex.*;

/** A snapshot of local descriptions only. No transfer or provider creation. */
final class CaptionCatalog {
    final String library;
    private final LibraryDraft draft;
    final Map<String,CaptionRevision> rows;
    final Set<String> stored;
    CaptionCatalog(LibraryDraft draft,VectorIndex index)throws Exception{
        this.draft=draft;
        draft.current();
        library=draft.library();
        rows=Collections.unmodifiableMap(draft.captions());
        draft.current();
        stored=index.retainCaptions(library,rows,draft::current);
        draft.current();
    }
    List<Hit> find(VectorIndex db,Model approved,Model response,String role,String op,
                   float[] query,int k,Set<String> filter)throws Exception{
        draft.current();
        Map<String,CaptionRevision> visible=new HashMap<>();
        for(String key:filter){
            CaptionRevision revision=rows.get(key);
            if(revision!=null&&stored.contains(key))visible.put(key,revision);
        }
        List<Hit> result=new CaptionSpace(db,library,approved).query(role,op,response,query,null,k,
                visible,()->Thread.currentThread().isInterrupted());
        draft.current();return result;
    }
}
