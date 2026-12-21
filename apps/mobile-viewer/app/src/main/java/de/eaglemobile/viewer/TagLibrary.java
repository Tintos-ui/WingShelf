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
    static String key(String text){return text.toLowerCase(Locale.ROOT);}
    static boolean contains(Collection<String> tags,String text){
        String folded=key(text);for(String t:tags)if(key(t).equals(folded))return true;return false;
    }
    // Exact choices are intentional. Never choose arbitrarily between legacy variants.
    static String canonical(String text,Collection<String> catalog){
        String q=text.trim(),folded=key(q);Set<String> matches=new LinkedHashSet<>();
        for(String t:catalog){if(t.equals(q))return t;if(key(t).equals(folded))matches.add(t);}
        return matches.size()==1?matches.iterator().next():matches.isEmpty()?q:null;
    }
    static Set<String> bulk(Collection<String> original,Collection<String> requested,Collection<String> catalog,boolean add){
        Set<String> next=new LinkedHashSet<>(original);
        if(!add){next.removeIf(t->contains(requested,t));return next;}
        for(String name:requested){
            if(contains(next,name))continue;
            String value=canonical(name,catalog);
            if(value==null)throw new IllegalArgumentException("Choose the exact spelling of an existing tag.");
            next.add(value);
        }
        return next;
    }
    static List<String> suggestions(Collection<String> catalog,Collection<String> selected,String query,int max){
        String q=key(query.trim());
        Set<String> used=new HashSet<>();for(String t:selected)used.add(key(t));
        ArrayList<String> out=new ArrayList<>();
        for(String t:catalog)if(!used.contains(key(t))&&key(t).contains(q))out.add(t);
        out.sort(Comparator.comparing((String t)->!key(t).equals(q)).thenComparing(t->!key(t).startsWith(q)).thenComparing(String.CASE_INSENSITIVE_ORDER).thenComparing(Comparator.naturalOrder()));
        if(out.size()>max)return new ArrayList<>(out.subList(0,max));
        return out;
    }
    static Set<String> replace(Collection<String> original,Collection<String> requested,Collection<String> catalog){
        Set<String> next=new LinkedHashSet<>();
        for(String name:requested){
            if(contains(next,name))continue;
            String value=canonical(name,catalog);
            if(value==null)throw new IllegalArgumentException("Choose the exact spelling of an existing tag.");
            for(String old:original)if(key(old).equals(key(value))){value=old;break;}
            next.add(value);
        }
        return next;
    }
}
