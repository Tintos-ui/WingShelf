package de.eaglemobile.viewer;

import java.util.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import static de.eaglemobile.viewer.VectorIndex.*;

/**
 * Identity of the exact approved text and frame set in a dedicated caption database.
 * Never reuse the visual index's assets table. No raw captions retained here.
 */
final class CaptionRevision {
    final Item indexed;
    private final Set<Long> times;

    CaptionRevision(Item original,Map<Long,String> captions){
        if(captions==null||captions.isEmpty()||captions.size()>128)throw new IllegalArgumentException();
        try{
            MessageDigest hash=MessageDigest.getInstance("SHA-256");
            field(hash,"caption-revision/1");
            field(hash,original.library);
            field(hash,original.id);
            field(hash,original.kind.name());
            field(hash,original.revision);
            SortedMap<Long,String> ordered=new TreeMap<>();
            for(Map.Entry<Long,String> e:captions.entrySet()){
                if(e.getKey()==null||e.getValue()==null||e.getValue().trim().isEmpty()
                        ||e.getValue().length()>4096||!StandardCharsets.UTF_8.newEncoder().canEncode(e.getValue()))
                    throw new IllegalArgumentException();
                original.validateFrame(e.getKey());
                ordered.put(e.getKey(),e.getValue());
            }
            if(ordered.containsKey(WHOLE)&&ordered.size()>1)throw new IllegalArgumentException();
            for(Map.Entry<Long,String> e:ordered.entrySet()){
                hash.update(ByteBuffer.allocate(8).putLong(e.getKey()).array());
                field(hash,e.getValue());
            }
            StringBuilder digest=new StringBuilder();
            for(byte b:hash.digest())digest.append(Character.forDigit((b>>>4)&15,16)).append(Character.forDigit(b&15,16));
            indexed=new Item(original.library,original.id,digest.toString(),original.kind);
            times=Collections.unmodifiableSet(new HashSet<>(ordered.keySet()));
        }catch(NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
    }
    private static void field(MessageDigest hash,String s){
        byte[] bytes=s.getBytes(StandardCharsets.UTF_8);
        hash.update(ByteBuffer.allocate(4).putInt(bytes.length).array());
        hash.update(bytes);
    }
    // Only call after validating the returned model and request identity.
    void replace(VectorIndex db,Model model,Map<Long,float[]> responses){
        Map<Long,float[]> copy=new LinkedHashMap<>(responses);
        if(!times.equals(copy.keySet()))throw new IllegalArgumentException();
        db.upsertBatch(model,indexed,copy);
    }
    boolean current(Hit hit){
        return indexed.library.equals(hit.item.library)&&indexed.id.equals(hit.item.id)
            &&indexed.revision.equals(hit.item.revision)&&indexed.kind==hit.item.kind&&times.contains(hit.frameMs);
    }
}
