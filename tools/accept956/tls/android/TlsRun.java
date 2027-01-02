package de.wingshelf.neutralcheck;
import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.lang.reflect.Field;
import java.util.*;
import javax.net.ssl.*;
import static java.nio.charset.StandardCharsets.US_ASCII;
public final class TlsRun extends Instrumentation {
    static void ok(boolean b){if(!b)throw new AssertionError();}
    void mark(String s){Bundle out=new Bundle();out.putString("step",s);sendStatus(1,out);}
    public void onCreate(Bundle args){super.onCreate(args);start();}
    List<byte[]> images=new ArrayList<>();
    static final int SEC=WindowManager.LayoutParams.FLAG_SECURE;
    static Socket control(int n)throws Exception{
        Socket s=new Socket(InetAddress.getByAddress(new byte[]{127,0,0,1}),49524);
        s.setSoTimeout(10000);s.getOutputStream().write(n);return s;
    }
    String ticket(Socket s)throws Exception{
        byte[] b=new byte[64];new DataInputStream(s.getInputStream()).readFully(b);return new String(b,US_ASCII);
    }
    void originalPolicy()throws Exception{
        BaselineSession old=new BaselineSession(null,new PrivateWifi());
        try(Socket ctl=control(11)){
            old.prepare(ticket(ctl));
            ctl.getOutputStream().write(old.ticket.fingerprint.getBytes(US_ASCII));
            try{old.activate(images);throw new AssertionError();}
            catch(SSLHandshakeException rejected){
                ok(old.grants==null&&old.diagnostic(rejected).startsWith("M05"));
                mark("BASELINE SHA256-only M05");
                for(Throwable t=rejected;t!=null;t=t.getCause())mark("cause "+t.getClass().getSimpleName());
            }
        }finally{old.close();ok(old.removed()&&old.sockets.isEmpty());}
    }
    void direct(int n)throws Exception{
        Session a=new Session(null,new PrivateWifi()),other=null;
        String expected=new String[]{"E05","M05","E05","E08","M","M","ok","E05"}[n];
        try(Socket ctl=control(n)){
            String code=ticket(ctl);
            a.prepare(code);
            if(n==6)ctl.getOutputStream().write(a.ticket.fingerprint.getBytes(US_ASCII));
            if(n==4||n==5){
                Field f=Session.class.getDeclaredField("keys");f.setAccessible(true);
                other=new Session(null,new PrivateWifi());
                if(n==5)other.prepare(code);
                f.set(a,n==4?new KeyManager[0]:f.get(other));
            }
            try{
                a.activate(images);
                ok(n==6&&a.grants!=null&&a.until-Session.now()<=120000&&a.until-Session.now()>115000);
                ok(a.end(false,new org.json.JSONObject()));
                mark("PASS E09 M09 R09 AndroidKeyStore, 15 grants, 120s, revoke");
            }catch(Exception e){
                String reason=a.diagnostic(e);
                mark("case "+n+" "+reason+" "+e.getClass().getSimpleName());
                ok(n!=6&&reason.startsWith(expected)&&a.grants==null);
                if(n==2)ok(reason.contains("Serverfingerabdruck"));
                if(n==7)ok(e instanceof SocketTimeoutException);
            }
        }finally{
            a.close();ok(a.removed()&&a.sockets.isEmpty());
            if(other!=null){other.close();ok(other.removed());}
        }
    }
    static TextView find(View v,String start){
        if(v instanceof TextView&&((TextView)v).getText().toString().startsWith(start))return (TextView)v;
        if(v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++){TextView t=find(g.getChildAt(i),start);if(t!=null)return t;}
        }
        return null;
    }
    void waitText(Activity a,String s){
        long end=Session.now()+15000;
        while(Session.now()<end){
            boolean[] seen={false};
            runOnMainSync(()->seen[0]=a.hasWindowFocus()&&find(a.getWindow().getDecorView(),s)!=null);
            if(seen[0])return;
            SystemClock.sleep(100);
        }
        throw new AssertionError();
    }
    void display(int n)throws Exception{
        Home a=(Home)startActivitySync(new Intent(getTargetContext(),Home.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        waitForIdleSync();
        waitText(a,"WLAN lokal prüfen");
        try(Socket ctl=control(n)){
            String code=ticket(ctl);
            runOnMainSync(()->{
                for(int i=0;i<a.pane.getChildCount();i++)if(a.pane.getChildAt(i) instanceof EditText)
                    ((EditText)a.pane.getChildAt(i)).setText("127.0.0.1");
                find(a.pane,"WLAN lokal prüfen").performClick();
                for(int i=0;i<a.pane.getChildCount();i++)if(a.pane.getChildAt(i) instanceof EditText)
                    ((EditText)a.pane.getChildAt(i)).setText(code);
                find(a.pane,"Einmalig koppeln").performClick();
            });
            if(n!=8){
                waitText(a,"Fingerabdruck vergleichen");
                // Only cancel a confirmed, in-flight TLS connection, never race TCP setup.
                ok(ctl.getInputStream().read()==1);
            }
            ok((a.getWindow().getAttributes().flags&SEC)!=0);
            if(n==9)runOnMainSync(()->find(a.pane,"Abbrechen").performClick());
            if(n==10){
                getUiAutomation().performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME);
                boolean[] paused={false};
                long end=SystemClock.elapsedRealtime()+800;
                do{
                    runOnMainSync(()->paused[0]=!a.foreground);
                    if(!paused[0])SystemClock.sleep(20);
                }while(!paused[0]&&SystemClock.elapsedRealtime()<end);
                ok(paused[0]);
                runOnMainSync(a::finish);
                waitForIdleSync();
                mark("PASS background");
                return;
            }
            waitText(a,"Screenshot-Ansicht");
            ActivityMonitor m=addMonitor(Report.class.getName(),null,false);
            runOnMainSync(()->find(a.pane,"Screenshot-Ansicht").performClick());
            Activity r=m.waitForActivityWithTimeout(10000);
            ok(r!=null);waitText(r,"WLAN-Test");
            String summary=r.getIntent().getStringExtra("summary");
            ok(summary.contains("Geräteschlüssel gelöscht")&&!summary.contains(code)&&!summary.contains("127.0.0.1")
               &&!summary.matches("(?s).*[A-Za-z0-9_-]{32,}.*")&&!summary.contains("qwen"));
            ok(n==8?summary.contains("Serverfingerabdruck"):summary.contains("Kopplung beendet"));
            ok((r.getWindow().getAttributes().flags&SEC)==0);
            if(n==8){
                android.graphics.Bitmap pic=getUiAutomation().takeScreenshot();
                ok(pic!=null&&pic.getWidth()>0&&pic.getHeight()>0);
                mark("PASS sanitized screenshot "+pic.getWidth()+"x"+pic.getHeight());
                // Capture only the fixed terminal diagnostic and never the pairing activity.
                waitText(r,"WLAN-Test");
                pic.recycle();
                // Only accept a distinct, resumed Report with the opposite configuration.
                // ActivityMonitor can still return the first instance from onResume.
                int initial=r.getResources().getConfiguration().orientation;
                ok(initial==1||initial==2);
                int expected=initial==1?2:1;
                int requested=expected==2?android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE:
                    android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;
                java.util.concurrent.CountDownLatch ready=new java.util.concurrent.CountDownLatch(1);
                Activity[] next={null};
                Application.ActivityLifecycleCallbacks observer=new Application.ActivityLifecycleCallbacks(){
                    public void onActivityCreated(Activity a,Bundle b){}
                    public void onActivityStarted(Activity a){}
                    public void onActivityResumed(Activity a){
                        if(a instanceof Report&&a!=r&&a.getResources().getConfiguration().orientation==expected){
                            next[0]=a;ready.countDown();
                        }
                    }
                    public void onActivityPaused(Activity a){}
                    public void onActivityStopped(Activity a){}
                    public void onActivitySaveInstanceState(Activity a,Bundle b){}
                    public void onActivityDestroyed(Activity a){}
                };
                r.getApplication().registerActivityLifecycleCallbacks(observer);
                try{
                    runOnMainSync(()->r.setRequestedOrientation(requested));
                    ok(ready.await(10,java.util.concurrent.TimeUnit.SECONDS));
                }finally{r.getApplication().unregisterActivityLifecycleCallbacks(observer);}
                Activity rotated=next[0];
                ok(rotated!=null&&rotated!=r);waitText(rotated,"WLAN-Test");
                ok((rotated.getWindow().getAttributes().flags&SEC)==0);
                ok(summary.equals(rotated.getIntent().getStringExtra("summary")));
                mark("PASS Report recreated "+initial+" to "+expected);
                runOnMainSync(()->find(rotated.getWindow().getDecorView(),"Schließen").performClick());
            }else runOnMainSync(r::finish);
            removeMonitor(m);waitForIdleSync();
            mark("PASS terminal report "+n);
        }
    }
    public void onStart(){
        int at=-1;
        try{
            ok("de.wingshelf.emulatortls".equals(getTargetContext().getPackageName()));
            ok(EntryActivity.LIMIT==300000);
            mark(SSLContext.getInstance("TLSv1.3").getProvider().getName());
            for(String name:new String[]{"still.jpg","motion-1.jpg","motion-2.jpg"}){
                try(InputStream in=getTargetContext().getAssets().open(name)){
                    ByteArrayOutputStream o=new ByteArrayOutputStream();int b;
                    while((b=in.read())!=-1)o.write(b);images.add(o.toByteArray());
                }
            }
            Session.purge();
            try(Socket closed=new Socket()){
                try{closed.connect(new InetSocketAddress(InetAddress.getByName("127.0.0.1"),49526),2000);throw new AssertionError();}
                catch(ConnectException expected){mark("PASS refused TCP control");}
            }
            at=11;originalPolicy();
            // Run the positive control before malformed inputs. Do not let a failed control skip cleanup.
            at=6;direct(at);
            for(at=0;at<8;at++)if(at!=6)direct(at);
            for(;at<11;at++)display(at);
            waitForIdleSync();
            for(String alias:Collections.list(Session.store().aliases()))ok(!alias.startsWith("ws-lab-only-"));
            Bundle result=new Bundle();result.putString("result","TLS_DEVICE_PASS");finish(Activity.RESULT_OK,result);
        }catch(Throwable e){
            mark("FAIL "+at+" "+e.getClass().getSimpleName()+" line "+e.getStackTrace()[0].getLineNumber());
            for(StackTraceElement f:e.getStackTrace())if(f.getClassName().startsWith("de.wingshelf."))mark(f.getMethodName()+" line "+f.getLineNumber());
            finish(Activity.RESULT_CANCELED,new Bundle());
        }
    }
}
