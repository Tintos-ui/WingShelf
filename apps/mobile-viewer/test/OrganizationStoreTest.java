package de.eaglemobile.viewer;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.json.*;
public final class OrganizationStoreTest {
 public static void main(String[] args)throws Exception{
  File root=Files.createTempDirectory("ws-org-test").toFile();
  try{
   String a=OfflineSyncTest.repeat("a",64),b=OfflineSyncTest.repeat("b",64);
   OrganizationStore store=new OrganizationStore(root,a);
   JSONObject filter=new JSONObject().put("q","coastal").put("include",new JSONArray().put("Nature")).put("exclude",new JSONArray());
   filter.put("days",7).put("from","2024-02-24").put("to","2024-03-01");
   JSONArray searches=new JSONArray().put(new JSONObject().put("id","test-1").put("name","Saved").put("sort","import-desc").put("filter",filter));
   store.saveSearches(searches);store.saveFavorites(new JSONArray().put("Nature"));store.saveCatalog(new JSONObject().put("groups",new JSONArray()).put("counts",new JSONObject().put("Nature",1)));
   String rev=store.searchSnapshot().getString("searchRevision");
   try{store.saveSearches(new JSONArray(),b,rev);throw new AssertionError("cross-library change");}catch(IOException expected){}
   OrganizationStore second=new OrganizationStore(root,a);
   second.saveSearches(new JSONArray(),a,rev);
   try{store.saveSearches(searches,a,rev);throw new AssertionError("lost newer edit");}catch(IOException expected){}
   assert store.searches().length()==0;
   store.saveSearches(searches,a,store.searchSnapshot().getString("searchRevision"));
   OrganizationStore reopened=new OrganizationStore(root,a);
   assert reopened.searches().getJSONObject(0).getJSONObject("filter").getString("q").equals("coastal");
   assert reopened.searches().getJSONObject(0).getJSONObject("filter").getInt("days")==7;
   assert reopened.favorites().getString(0).equals("Nature");
   assert reopened.catalog().getJSONObject("counts").getInt("Nature")==1;
   assert new OrganizationStore(root,b).searches().length()==0;
   reopened.saveFolderAppearance("FOLDER",new JSONObject().put("color","blue").put("symbol","camera").put("pinned",true));
   assert new OrganizationStore(root,a).folderDecorations().getJSONObject("FOLDER").getBoolean("pinned");
   assert new OrganizationStore(root,b).folderDecorations().length()==0;
   try{reopened.saveFolderAppearance("FOLDER",new JSONObject().put("color","url(foo)").put("symbol","camera").put("pinned",true));throw new AssertionError("Invalid appearance accepted");}catch(JSONException|IOException expected){}
   reopened.saveFolderAppearance("FOLDER",new JSONObject().put("color","default").put("symbol","folder").put("pinned",false));
   assert reopened.folderDecorations().length()==0;
   try{reopened.saveSearches(new JSONArray().put(new JSONObject()));throw new AssertionError("Invalid search accepted");}catch(JSONException|IOException expected){}
   assert reopened.searches().length()==1;
   reopened.clear();assert new OrganizationStore(root,a).searches().length()==0;
  }finally{try(java.util.stream.Stream<Path> paths=Files.walk(root.toPath())){paths.sorted(Comparator.reverseOrder()).forEach(p->{try{Files.deleteIfExists(p);}catch(IOException ignored){}});}}
  System.out.println("Organization storage: persistent filters, favorites, scoped data and invalid-input rejection: PASS");
 }
}
