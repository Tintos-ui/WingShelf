package de.eaglemobile.viewer;

import java.io.IOException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/** Apply one reviewed change to a fixed selection in a single local index commit. */
final class BulkMetadata {
    private BulkMetadata() {}

    /** No history file. The viewer cannot supply the values to restore. */
    static final class Undo {
        final String library,version,field;
        private final Map<String,Object> before;
        private final int tagCount;
        private volatile boolean conflicted;
        private Undo(OfflineStore store,String field,Map<String,Object> before,int tagCount){
            library=store.deviceId;
            version=store.current.file.getName();
            this.field=field;
            this.before=before;
            this.tagCount=tagCount;
        }

        int count(){return before.size();}
        boolean matches(OfflineStore store){
            OfflineStore.Snapshot snapshot=store==null?null:store.current;
            return !conflicted&&snapshot!=null&&snapshot.localLibrary&&library.equals(store.deviceId)
                    &&version.equals(snapshot.file.getName());
        }

        void restore(OfflineStore store)throws Exception{
            synchronized(store){
                if(!matches(store))throw new IOException("The library has changed. Undo is unavailable.");
                JSONObject doc;
                try{doc=LocalLibrary.document(store);}
                catch(IOException failure){
                    if(!store.current.file.isFile())conflicted=true;
                    throw failure;
                }
                Map<String,JSONObject> rows=LocalTrashStore.rows(doc);
                for(Map.Entry<String,Object> entry:before.entrySet()){
                    JSONObject row=rows.get(entry.getKey());
                    if(row==null)throw new IOException("A changed item is missing.");
                    if("reviewed metadata".equals(field)){
                        JSONObject patch=(JSONObject)entry.getValue();
                        for(java.util.Iterator<String> keys=patch.keys();keys.hasNext();){String k=keys.next();row.put(k,patch.get(k));}
                    }else row.put(field,entry.getValue());
                    row.put("modifiedAt",System.currentTimeMillis());
                }
                if("tags".equals(field)||"reviewed metadata".equals(field)){
                    // Adding tags can only append to the catalog. No other commit is allowed.
                    JSONArray tags=doc.getJSONArray("savedTags");
                    if(tags.length()<tagCount)throw new IOException("Tag catalog changed.");
                    while(tags.length()>tagCount)tags.remove(tags.length()-1);
                }
                try{LocalLibrary.save(store,doc);}
                catch(OfflineStore.StaleCatalog conflict){
                    conflicted=true;
                    throw conflict;
                }
            }
        }
    }

    // Match ECMAScript trim, including NBSP and the byte order mark in older titles.
    private static boolean edgeSpace(char c){
        return Character.isSpaceChar(c)||(c>=9&&c<=13)||c==0xfeff;
    }

    private static String titleKey(String name){
        int start=0,end=name.length();
        while(start<end&&edgeSpace(name.charAt(start)))start++;
        while(end>start&&edgeSpace(name.charAt(end-1)))end--;
        return java.text.Normalizer.normalize(name.substring(start,end),java.text.Normalizer.Form.NFC)
                .toLowerCase(java.util.Locale.ROOT);
    }

    static int apply(OfflineStore store,JSONObject action)throws Exception{
        return applyReviewed(store,action).count();
    }

    static Undo applyReviewed(OfflineStore store, JSONObject action) throws Exception {
        synchronized (store) {
            JSONObject doc = LocalLibrary.document(store);
            if (!"bulk-metadata".equals(action.opt("kind")) ||
                !store.deviceId.equals(action.opt("libraryKey")) ||
                !store.current.file.getName().equals(action.opt("version"))) {
                throw new IOException("Library changed. Review the selection and try again.");
            }
            JSONArray selection = action.getJSONArray("ids");
            if (selection.length() < 1 || selection.length() > 100)
                throw new IOException("Choose 1–100 items.");
            String field = action.getString("field"), mode = action.getString("mode");
            Object value = action.get("value");
            boolean text="annotation".equals(field)||"url".equals(field);
            boolean fill="fill".equals(mode) && text;
            boolean clear="clear".equals(mode) && text && "".equals(value);
            boolean append="append".equals(mode) && "annotation".equals(field);
            boolean folder = "folders".equals(field);
            boolean rename = "name".equals(field), tag = "tags".equals(field);
            Map<String,String> parents=folder?OfflineStore.parents(doc):null;
            Set<String> targets=new LinkedHashSet<>();
            if (rename) {
                if (!"sequence".equals(mode) || !(value instanceof JSONArray)
                        || ((JSONArray)value).length()!=selection.length())
                    throw new IOException("Review a name for every selected item.");
                for (int k=0; k<selection.length(); k++) {
                    Object name=((JSONArray)value).get(k);
                    InlineEdit.validateType(field,name,true);
                    if (!targets.add(titleKey((String)name)))
                        throw new IOException("Choose distinct names.");
                }
            } else if (tag) {
                InlineEdit.validateType(field,value,true);
                if (!"add".equals(mode) || ((JSONArray)value).length()==0)
                    throw new IOException("Choose at least one tag.");
            } else if (folder) {
                if (!("add".equals(mode) || "remove".equals(mode)) ||
                    !(value instanceof String) || !parents.containsKey((String)value))
                    throw new IOException("Choose an existing folder.");
            } else {
                if ((!clear && !fill && !append && !"replace".equals(mode)) || !Arrays.asList("annotation","url","rating").contains(field))
                    throw new IOException("Unsupported metadata change.");
                if (!clear && value instanceof String && ((String)value).trim().isEmpty())
                    throw new IOException("Enter a new value.");
                InlineEdit.validateType(field,value,true);
            }
            Map<String,JSONObject> rows = LocalTrashStore.rows(doc);
            int tagCount=doc.getJSONArray("savedTags").length();
            Map<String,String> tagNames=tag?LocalLibraryOrganization.tagMap(doc.getJSONArray("savedTags")):null;
            Map<String,Object> previous=new LinkedHashMap<>();
            Set<String> seen=new LinkedHashSet<>();
            for (int i=0; i<selection.length(); ++i) {
                Object id = selection.get(i);
                if (!(id instanceof String) || !rows.containsKey(id) || !seen.add((String)id))
                    throw new IOException("Selection is unavailable or contains repeated items.");
                Object desired = value;
                if (rename) {
                    desired = ((JSONArray)value).getString(i);
                } else if (tag) {
                    Map<String,String> merged = new LinkedHashMap<>();
                    for (JSONArray list : new JSONArray[]{rows.get(id).getJSONArray(field), (JSONArray)value})
                        for (int k=0; k<list.length(); k++)
                            merged.putIfAbsent(TagLibrary.key(list.getString(k)),list.getString(k));
                    desired = new JSONArray(merged.values());
                } else if (folder) {
                    Set<String> assigned = new LinkedHashSet<>();
                    JSONArray before = rows.get(id).getJSONArray(field);
                    for (int j=0; j<before.length(); ++j) assigned.add(before.getString(j));
                    if ("add".equals(mode)) assigned.add((String)value);
                    else assigned.remove(value);
                    desired = new JSONArray(assigned);
                }
                JSONObject row=rows.get(id);
                Object prior=row.opt(field),modified=row.opt("modifiedAt");
                if(fill || append || clear){
                    if(!(prior instanceof String))throw new IOException("Missing field data. Reopen the selection.");
                    String old=(String)prior;
                    if(clear && old.isEmpty())throw new IOException("Field already empty. Review the selection again.");
                    if(fill && !old.isEmpty())throw new IOException("Field already filled. Review the selection again.");
                    if(append && !old.isEmpty()){
                        if(old.equals(value)||old.endsWith("\n"+value))
                            throw new IOException("Note already present. Review the selection again.");
                        desired=old+"\n"+value;
                        InlineEdit.validateType(field,desired,true);
                    }
                }
                LocalLibrary.apply(doc,row,new JSONObject().put(field,desired),tagNames,parents);
                if(prior!=null&&prior.toString().equals(row.get(field).toString()))
                    row.put("modifiedAt",modified);
                else previous.put((String)id,prior);
            }
            if(rename){
                for(Map.Entry<String,JSONObject> entry:rows.entrySet()){
                    if(!seen.contains(entry.getKey())&&targets.contains(titleKey(entry.getValue().optString("name"))))
                        throw new IOException("A title is already in use. Review the selection and try again.");
                }
            }
            if(previous.isEmpty())throw new IOException("No changes. All selected items already match.");
            LocalLibrary.save(store,doc);
            return new Undo(store,field,previous,tagCount);
        }
    }
    // Only a foreground native review may call this. Never parse this payload from a URL.
    static Undo vision(OfflineStore store,String key,String version,Map<String,JSONObject> edits)throws Exception{
        synchronized(store){
            if(!store.deviceId.equals(key)||store.current==null||!store.current.localLibrary
                    ||!store.current.file.getName().equals(version)||edits.isEmpty()||edits.size()>4)
                throw new IOException("Selection expired.");
            JSONObject doc=LocalLibrary.document(store);
            Map<String,JSONObject> rows=LocalTrashStore.rows(doc);
            JSONArray catalog=doc.getJSONArray("savedTags");
            int count=catalog.length();
            Map<String,String> names=LocalLibraryOrganization.tagMap(catalog);
            Map<String,Object> previous=new LinkedHashMap<>();
            Set<String> renamed=new LinkedHashSet<>();
            for(Map.Entry<String,JSONObject> entry:edits.entrySet()){
                String id=entry.getKey();
                JSONObject patch=entry.getValue(),row=rows.get(id),old=new JSONObject(),next=new JSONObject();
                OfflineStore.Ref ref=store.current.ref(id,"media");
                if(row==null||ref==null||!store.complete(ref)||store.current.restored.contains(id)||patch.length()==0)
                    throw new IOException("Unavailable original.");
                for(java.util.Iterator<String> keys=patch.keys();keys.hasNext();){
                    String field=keys.next();
                    if(!Arrays.asList("name","annotation","tags").contains(field))throw new IOException("Invalid field.");
                    Object value=patch.get(field);
                    InlineEdit.validateType(field,value,true);
                    if("tags".equals(field)){
                        Map<String,String> merged=new LinkedHashMap<>();
                        for(JSONArray list:new JSONArray[]{row.getJSONArray(field),(JSONArray)value}){
                            for(int i=0;i<list.length();i++){
                                String tag=list.getString(i);
                                merged.putIfAbsent(TagLibrary.key(tag),tag);
                            }
                        }
                        value=new JSONArray(merged.values());
                    }else if(((String)value).trim().isEmpty())throw new IOException("Empty replacement.");
                    if(row.get(field).toString().equals(value.toString()))continue;
                    old.put(field,row.get(field));next.put(field,value);
                }
                if(old.length()==0)continue;
                if(old.has("name"))renamed.add(id);
                LocalLibrary.apply(doc,row,next,names,null);
                previous.put(id,old);
            }
            if(previous.isEmpty())throw new IOException("No changes.");
            Set<String> titles=new LinkedHashSet<>();
            for(String id:renamed)if(!titles.add(titleKey(rows.get(id).getString("name"))))
                throw new IOException("Duplicate title.");
            for(Map.Entry<String,JSONObject> item:rows.entrySet())
                if(!renamed.contains(item.getKey())&&titles.contains(titleKey(item.getValue().getString("name"))))
                    throw new IOException("Duplicate title.");
            LocalLibrary.save(store,doc);
            return new Undo(store,"reviewed metadata",previous,count);
        }
    }
}
