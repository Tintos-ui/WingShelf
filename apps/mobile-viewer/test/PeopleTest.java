package de.eaglemobile.viewer;
import java.io.*;
import java.nio.file.*;
import java.util.*;

public class PeopleTest {
    interface Op { void run() throws Exception; }
    static void refused(Op op)throws Exception{
        try{op.run();throw new AssertionError("Unexpected acceptance");}
        catch(IOException|IllegalArgumentException|org.json.JSONException expected){}
    }
    public static void main(String[] args)throws Exception{
        File root=Files.createTempDirectory("people").toFile();
        File f=new File(root,"a/data");
        People p=new People(f,"one");
        p.create("Nova","Star, Sky","x:r1");
        assert p.find("sKy").size()==1;
        String a=p.find("nova").get(0).id;
        p.create("Mica","","x:r1");
        String b=p.find("mica").get(0).id;
        assert p.linked("x:r1")&&!p.linked("x:r2");
        Set<String> labels=new LinkedHashSet<>(Arrays.asList(a,b));
        Set<String> items=new LinkedHashSet<>(Arrays.asList("x:r1","y:r2","z:r3"));
        People staleBatch=new People(f,"one");
        refused(()->p.assign(new HashSet<>(Arrays.asList(a,"unknown")),items));
        refused(()->p.assign(labels,Collections.singleton("bad")));
        refused(()->p.assign(Collections.emptySet(),items));
        Set<String> tooMany=new HashSet<>();
        for(int i=0;i<=100;i++)tooMany.add("item"+i+":r");
        refused(()->p.assign(labels,tooMany));
        assert p.assigned().size()==1;
        assert p.assign(labels,items)==4;
        People checkBatch=new People(f,"one");
        assert checkBatch.find("star").get(0).links.equals(items);
        assert checkBatch.find("mica").get(0).links.equals(items);
        assert !checkBatch.linked("y:r3");
        refused(()->new People(f,"two"));
        refused(()->staleBatch.assign(labels,items));
        assert p.assign(labels,items)==0;
        p.undo();
        assert new People(f,"one").assigned().equals(Collections.singleton("x:r1"));
        assert !p.canUndo();
        assert new People(f,"one").linked("x:r1");
        assert !new People(new File(root,"b/data"),"two").linked("x:r1");
        refused(()->new People(f,"two"));
        refused(()->p.create("STAR","","y:r1"));
        refused(()->p.rename(b,"Nova",""));
        People stale=new People(f,"one");
        p.toggle(a,"y:r1");
        byte[] beforeQuery=Files.readAllBytes(f.toPath());
        assert p.combine(a,b,People.Match.BOTH).equals(Collections.singleton("x:r1"));
        assert p.combine(a,b,People.Match.EITHER).size()==2;
        assert p.combine(a,b,People.Match.EXCEPT).equals(Collections.singleton("y:r1"));
        assert p.combine(b,a,People.Match.EXCEPT).isEmpty();
        refused(()->p.combine(a,"foreign",People.Match.BOTH));
        refused(()->p.combine(a,a,People.Match.EITHER));
        assert Arrays.equals(beforeQuery,Files.readAllBytes(f.toPath()));
        refused(()->stale.rename(b,"Other",""));
        assert new People(f,"one").find("nova").get(0).links.size()==2;
        p.bookmark(a,b,People.Match.BOTH);
        assert new People(f,"one").rules().size()==1;
        assert p.rules().get(0).label(p).equals("Nova and Mica");
        refused(()->p.bookmark(b,a,People.Match.BOTH));
        refused(()->p.bookmark(a,"foreign",People.Match.EITHER));
        assert new People(new File(root,"b/data"),"two").rules().isEmpty();
        refused(()->stale.bookmark(a,b,People.Match.EXCEPT));
        p.rename(a,"Vega","Harbor");
        assert p.rules().get(0).label(p).equals("Vega and Mica");
        p.rename(a,"Vega"," Harbor ");
        assert p.find("sky").isEmpty();
        p.undo();
        assert p.find("sky").size()==1;
        p.toggle(a,"x:r1");assert p.linked("x:r1");
        p.remove(b);assert !p.linked("x:r1");
        assert p.rules().isEmpty();
        p.undo();assert p.linked("x:r1");assert p.rules().size()==1;
        p.clear();assert new People(f,"one").find("").isEmpty();
        assert p.rules().isEmpty();
        p.undo();assert p.linked("x:r1");assert p.rules().size()==1;
        p.forget(p.rules().get(0));
        assert new People(f,"one").rules().isEmpty()&&p.linked("x:r1");
        p.undo();assert p.rules().size()==1;
        Files.write(f.toPath(),new byte[]{1});
        refused(()->new People(f,"one"));
        refused(()->p.clear());
        assert p.linked("x:r1")&&f.length()==1;
    }
}
