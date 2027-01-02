package de.eaglemobile.viewer;

import java.util.*;
import java.util.function.BooleanSupplier;
import static de.eaglemobile.viewer.VectorIndex.*;

/** Local-only boundary downstream of already authenticated, validated response data.
 * The caller owns grant/reply matching and supplies the exact current catalog scope.
 * No protocol parsing, transport, model selection fallback or content access here.
 */
final class CaptionSpace {
    private final String library;
    private final Model selected;
    private final VectorIndex index;

    CaptionSpace(VectorIndex index,String library,Model selected){
        if(!Connection.secret(library)||selected==null||!Connection.secret(selected.version))
            throw new IllegalArgumentException("Missing library or recipe identity");
        this.index=Objects.requireNonNull(index);this.library=library;this.selected=selected;
    }
    private void verify(String role,String op,String expected,Model reported){
        if(!"embedding".equals(role)||!expected.equals(op)||reported==null||
                !selected.name.equals(reported.name)||!selected.digest.equals(reported.digest)
                ||selected.dim!=reported.dim||!selected.version.equals(reported.version))
            throw new IllegalArgumentException("Embedding operation or model mismatch");
    }
    void store(String role,String operation,Model reported,CaptionRevision revision,Map<Long,float[]> frames){
        verify(role,operation,"caption.embed",reported);
        if(!library.equals(revision.indexed.library))throw new IllegalArgumentException("Library mismatch");
        revision.replace(index,selected,frames);
    }
    List<Hit> query(String role,String operation,Model reported,float[] values,Kind kind,int limit,
                    Map<String,CaptionRevision> visible,BooleanSupplier stopped){
        verify(role,operation,"query.embed",reported);
        if(visible==null||visible.size()>MAX_ROWS)throw new IllegalArgumentException("Invalid scope");
        Map<String,CaptionRevision> scope=new HashMap<>();
        for(Map.Entry<String,CaptionRevision> entry:visible.entrySet()){
            if(stopped.getAsBoolean())throw new java.util.concurrent.CancellationException();
            CaptionRevision r=entry.getValue();
            if(r==null||!r.indexed.id.equals(entry.getKey())||!r.indexed.library.equals(library))
                throw new IllegalArgumentException("Invalid catalog selection");
            scope.put(entry.getKey(),r);
        }
        return index.assets(selected,values,library,kind,limit,stopped,h->{
            CaptionRevision r=scope.get(h.item.id);
            return r!=null&&r.current(h);
        });
    }
    void forgetModel(){index.deleteSpace(library,selected);}
}
