package de.eaglemobile.viewer;
import java.io.*;
import java.util.*;
import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import static org.junit.Assert.*;

public class PeopleUpgradeTest {
 final Context ctx=InstrumentationRegistry.getInstrumentation().getTargetContext();
 final File f=new File(ctx.getFilesDir(),"phase/lab.json");
 People open()throws Exception{return new People(f,"lab");}
 void code(int expected)throws Exception{assertEquals(expected,ctx.getPackageManager().getPackageInfo(ctx.getPackageName(),0).versionCode);}
 @Test public void oldLabels()throws Exception{
  code(954);assertFalse(f.exists());People p=open();
  p.create("Nova","Star","x:r1");p.create("Mica","Moon","x:r1");
  String a=p.find("Star").get(0).id,b=p.find("Moon").get(0).id;
  p.toggle(a,"y:r2");p.bookmark(a,b,People.Match.EXCEPT);
  assertEquals(Collections.singleton("y:r2"),open().combine(a,b,People.Match.EXCEPT));
 }
 @Test public void newLabels()throws Exception{
  code(955);People p=open();assertEquals(1,p.rules().size());
  String a=p.find("Star").get(0).id,b=p.find("Moon").get(0).id;
  assertEquals(a,p.rules().get(0).a);assertEquals(b,p.rules().get(0).b);
  assertEquals(People.Match.EXCEPT,p.rules().get(0).match);
  assertEquals(Collections.singleton("y:r2"),p.combine(a,b,People.Match.EXCEPT));
  assertFalse(p.linked("y:r3"));assertFalse(p.linked("z:r1"));
  try{new People(f,"other");fail();}catch(IOException expected){}
  p.move(a,null,"Ion","Light",Collections.singleton("y:r2"));
  assertEquals(Collections.singleton("y:r2"),open().find("Light").get(0).links);
  p.undo();assertTrue(open().find("Ion").isEmpty());
  p.merge(p.previewMerge(a,b));assertEquals(a,open().find("Moon").get(0).id);
  p.undo();assertEquals(b,open().find("Moon").get(0).id);
  assertEquals(Collections.singleton("y:r2"),open().combine(a,b,open().rules().get(0).match));
 }
}
