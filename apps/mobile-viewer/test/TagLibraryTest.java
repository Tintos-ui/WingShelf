package de.eaglemobile.viewer;
import org.json.*;
import java.util.*;
import java.nio.file.*;
import java.io.*;

public class TagLibraryTest {
    static void check(boolean b,String label){if(!b)throw new AssertionError(label);}
    public static void main(String[] args)throws Exception{
        List<String> tags=TagLibrary.values(new JSONArray().put("Landscape").put("Nature").put("Landscape").put("Mountains").put("Sunset"));
        check(tags.size()==4,"deduplicate catalog");
        check(TagLibrary.canonical(" landscape ",tags).equals("Landscape"),"preserve known spelling");
        check(TagLibrary.canonical("New tag",tags).equals("New tag"),"new tag");
        List<String> duplicates=Arrays.asList("Car","car","Blue");
        check(TagLibrary.canonical("CAR",duplicates)==null,"ambiguous spelling needs explicit choice");
        check(TagLibrary.canonical("car",duplicates).equals("car"),"exact legacy tag remains selectable");
        check(TagLibrary.bulk(Arrays.asList("Car","car"),Arrays.asList("CAR","Blue"),duplicates,true).equals(new LinkedHashSet<>(Arrays.asList("Car","car","Blue"))),"preserve legacy assignments and add case-insensitively");
        check(TagLibrary.bulk(Arrays.asList("Car","car","Blue"),Arrays.asList("CAR"),duplicates,false).equals(Collections.singleton("Blue")),"explicit bulk removal matches all case variants");
        check(TagLibrary.bulk(Collections.emptyList(),Arrays.asList("LANDSCAPE","landscape"),tags,true).equals(Collections.singleton("Landscape")),"reuse spelling and avoid duplicates");
        check(TagLibrary.replace(Arrays.asList("Car","Old"),Arrays.asList("car","Blue","BLUE"),duplicates).equals(new LinkedHashSet<>(Arrays.asList("Car","Blue"))),"replace keeps matching spelling, drops other tags, avoids duplicate additions");
        check(TagLibrary.replace(Collections.emptyList(),Arrays.asList("NATURE","Nature"),tags).equals(Collections.singleton("Nature")),"paste uses canonical spelling");
        check(TagLibrary.suggestions(tags,Collections.singleton("nature"),"a",10).equals(Arrays.asList("Landscape","Mountains")),"search without selected tag");
        check(TagLibrary.suggestions(tags,Collections.emptySet(),"",1).size()==1,"bounded suggestions");
        File tmp=Files.createTempDirectory("wingshelf-tags").toFile();
        try{
            String id=OfflineSyncTest.repeat("a",64);
            OfflineStore off=new OfflineStore(tmp,id);
            off.saveTags(new JSONArray(tags));check(off.current==null,"no media required");
            off.prune(null);check(new OfflineStore(tmp,id).tags().equals(tags),"persistent library tags");
            check(new OfflineStore(tmp,OfflineSyncTest.repeat("b",64)).tags().isEmpty(),"per-pairing scope");
            off.clear();check(off.tags().equals(tags),"media clear retains catalog");
            off.clearTags();check(off.tags().isEmpty(),"remove connection clears tags");
        }finally{try(java.util.stream.Stream<Path> paths=Files.walk(tmp.toPath())){paths.sorted(Comparator.reverseOrder()).forEach(p->{try{Files.deleteIfExists(p);}catch(IOException ignored){}});}}
        System.out.println("Tag library: canonical spelling, bounded search, persistent cache, pairing isolation, cleanup: PASS");
    }
}
