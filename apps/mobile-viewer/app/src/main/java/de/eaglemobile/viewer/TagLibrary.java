package de.eaglemobile.viewer;

import org.json.*;
import java.util.*;

// A cached list is scoped to the paired library. Suggestions preserve Eagle's spelling.
final class TagLibrary {
    static final int MAX_BYTES=4*1024*1024;
    static List<String> values(JSONArray rows)throws JSONException{
        LinkedHashSet<String> out=new LinkedHashSet<>();
        if(rows!=null)for(int i=0;i<rows.length();i++){
            String s=rows.getString(i);
            if(!s.isEmpty()&&s.length()<=256)out.add(s);
        }
        ArrayList<String> sorted=new ArrayList<>(out);
        sorted.sort(String.CASE_INSENSITIVE_ORDER.thenComparing(Comparator.naturalOrder()));
        return sorted;
    }
    static String canonical(String text,Collection<String> catalog){
        String q=text.trim();for(String t:catalog)if(t.equals(q))return t;
        for(String t:catalog)if(t.equalsIgnoreCase(q))return t;
        return q;
    }
    static List<String> suggestions(Collection<String> catalog,Collection<String> selected,String query,int max){
        String q=query.trim().toLowerCase(Locale.ROOT);
        Set<String> used=new HashSet<>();for(String t:selected)used.add(t.toLowerCase(Locale.ROOT));
        ArrayList<String> out=new ArrayList<>();
        for(String t:catalog)if(!used.contains(t.toLowerCase(Locale.ROOT))&&t.toLowerCase(Locale.ROOT).contains(q))out.add(t);
        out.sort(Comparator.comparing((String t)->!t.toLowerCase(Locale.ROOT).startsWith(q)).thenComparing(String.CASE_INSENSITIVE_ORDER).thenComparing(Comparator.naturalOrder()));
        if(out.size()>max)return new ArrayList<>(out.subList(0,max));
        return out;
    }
}
