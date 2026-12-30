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

    static int apply(OfflineStore store, JSONObject action) throws Exception {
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
            boolean folder = "folders".equals(field);
            boolean rename = "name".equals(field), tag = "tags".equals(field);
            if (rename) {
                if (!"sequence".equals(mode) || !(value instanceof JSONArray)
                        || ((JSONArray)value).length()!=selection.length())
                    throw new IOException("Review a name for every selected item.");
                Set<String> names = new LinkedHashSet<>();
                for (int k=0; k<selection.length(); k++) {
                    Object name=((JSONArray)value).get(k);
                    InlineEdit.validateType(field,name,true);
                    if (!names.add(((String)name).toLowerCase(java.util.Locale.ROOT)))
                        throw new IOException("Choose distinct names.");
                }
            } else if (tag) {
                InlineEdit.validateType(field,value,true);
                if (!"add".equals(mode) || ((JSONArray)value).length()==0)
                    throw new IOException("Choose at least one tag.");
            } else if (folder) {
                if (!("add".equals(mode) || "remove".equals(mode)) ||
                    !(value instanceof String) || !OfflineStore.parents(doc).containsKey((String)value))
                    throw new IOException("Choose an existing folder.");
            } else {
                if (!"replace".equals(mode) || !Arrays.asList("annotation","url","rating").contains(field))
                    throw new IOException("Unsupported metadata change.");
                if (value instanceof String && ((String)value).trim().isEmpty())
                    throw new IOException("Enter a new value.");
                InlineEdit.validateType(field,value,true);
            }
            Map<String,JSONObject> rows = LocalTrashStore.rows(doc);
            Map<String,JSONObject> patches = new LinkedHashMap<>();
            for (int i=0; i<selection.length(); ++i) {
                Object id = selection.get(i);
                if (!(id instanceof String) || !rows.containsKey(id) || patches.containsKey(id))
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
                patches.put((String)id,new JSONObject().put(field,desired));
            }
            return LocalLibrary.editMany(store,patches);
        }
    }
}
