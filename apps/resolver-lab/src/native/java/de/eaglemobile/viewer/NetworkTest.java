package de.eaglemobile.viewer;

import android.app.Instrumentation;
import android.content.Context;
import android.os.*;
import android.system.*;
import java.io.*;
import java.net.InetAddress;
import java.nio.file.*;
import java.util.Comparator;
import java.util.stream.Stream;
import org.json.JSONObject;
import static de.eaglemobile.viewer.PublicFixture.*;

public final class NetworkTest extends Instrumentation {
    private Bundle input;
    @Override public void onCreate(Bundle args){super.onCreate(args);input=args;start();}
    @Override public void onStart(){
        Bundle result=new Bundle();
        try{
            runTest(result);
            result.putString("network","PASS Android HTTPS to saved MP4");
            finish(android.app.Activity.RESULT_OK,result);
        }catch(Throwable e){
            result.putString("failure",android.util.Log.getStackTraceString(e));
            finish(android.app.Activity.RESULT_CANCELED,result);
        }
    }
    private interface Attempt{void run()throws Exception;}
    private static void deny(Attempt a)throws Exception{
        try{a.run();}catch(IOException expected){return;}
        throw new AssertionError("Unexpected acceptance");
    }
    private static int rows(OfflineStore library)throws Exception{
        return LocalLibrary.document(library).getJSONArray("items").length();
    }
    private void runTest(Bundle result)throws Exception{
        Context context=getTargetContext();
        check(Build.VERSION.SDK_INT==37&&Os.sysconf(OsConstants._SC_PAGESIZE)==16384);
        check(context.checkSelfPermission("android.permission.INTERNET")==0);
        check("yes".equals(input.getString("selected"))&&"dash-0+1".equals(input.getString("preview"))
            &&"yes".equals(input.getString("save")));
        for(String ip:new String[]{"127.0.0.1","::1","10.0.2.2","169.254.169.254","8.8.8.8"})
            check(!allowed(InetAddress.getByName(ip)));
        File root=Files.createTempDirectory(context.getCacheDir().toPath(),"native-").toFile();
        try{
            File scratch=new File(root,"stage");check(scratch.mkdir());
            Connection c=LocalLibrary.create(root,"Fixture library","");
            OfflineStore library=LocalLibrary.storage(root,c.deviceId);
            check(rows(library)==0);
            try(ReviewedImport denied=new ReviewedImport(context,library,scratch)){
                deny(()->denied.review(PAGE,false));
                for(String s:new String[]{PAGE+"?x",PAGE+"#x",PAGE.replace(HOST,"account@"+HOST),
                        PAGE.replace(HOST,HOST+":443"),"http://localhost","https://127.0.0.1"})
                    deny(()->denied.review(s,true));
                deny(()->denied.save(true));check(denied.requests()==0);
            }
            try(ReviewedImport cancelled=new ReviewedImport(context,library,scratch)){
                String id=cancelled.review(PAGE,true);
                check("dash-0+1".equals(id)&&cancelled.requests()==2);
                deny(()->cancelled.preview("other"));
                cancelled.cancel();deny(()->cancelled.preview(id));
                check(cancelled.requests()==2);
            }
            check(rows(library)==0&&scratch.list().length==0);
            result.putString("cancel","2 metadata 0 segments 0 rows 0 staging files");
            String hash;
            try(ReviewedImport flow=new ReviewedImport(context,library,scratch)){
                String selected=flow.review(PAGE,true);
                check(flow.requests()==2&&rows(library)==0&&scratch.list().length==0);
                result.putString("choice",selected);
                String details=flow.preview(input.getString("preview"));
                result.putString("preview",details);
                hash=flow.digest();
                deny(()->flow.save(false));
                check(rows(library)==0&&scratch.list().length==1);
                JSONObject row=flow.save(true);
                check(hash.equals(row.getString("sha256")));
                deny(()->flow.save(true));
                result.putString("requests",flow.requests()+" GET "+flow.bytes()+" bytes");
            }
            OfflineStore reopened=LocalLibrary.storage(root,c.deviceId);
            check(rows(reopened)==1&&scratch.list().length==0);
            JSONObject item=LocalLibrary.document(reopened).getJSONArray("items").getJSONObject(0);
            File original=reopened.target(new OfflineStore.Ref(item.getString("id"),
                    item.getJSONObject("offlineFiles").getJSONObject("media")));
            check(hash.equals(ImportQueue.digest(original,new SyncClient.Cancel())));
            WebVideo.verify(original,()->false);
            WebVideo.details(original,8000,true);
            result.putString("saved","1 row 0 staging files "+original.length()+" bytes sha256="+hash);
        }finally{
            try(Stream<Path> stream=Files.walk(root.toPath())){
                for(Path p:stream.sorted(Comparator.reverseOrder()).toArray(Path[]::new))Files.delete(p);
            }
        }
    }
}
