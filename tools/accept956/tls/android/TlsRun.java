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
    org.json.JSONArray plan;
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
            try{old.begin();throw new AssertionError();}
            catch(SSLHandshakeException rejected){
                ok(old.grants==null&&old.diagnostic(rejected).startsWith("M05"));
                mark("BASELINE SHA256-only M05");
                for(Throwable t=rejected;t!=null;t=t.getCause())mark("cause "+t.getClass().getSimpleName());
            }
        }finally{old.close();ok(old.removed()&&old.sockets.isEmpty());}
    }
    void direct(int n)throws Exception{
        Session a=new Session(null,new PrivateWifi()),other=null;
        String expected=n==13?"v3":new String[]{"E05","M05","E05","E08","M","M","ok","E05"}[n];
        try(Socket ctl=control(n)){
            String code=ticket(ctl);
            a.prepare(code);
            if(n==6||n==13)ctl.getOutputStream().write(a.ticket.fingerprint.getBytes(US_ASCII));
            if(n==4||n==5){
                Field f=Session.class.getDeclaredField("keys");f.setAccessible(true);
                other=new Session(null,new PrivateWifi());
                if(n==5)other.prepare(code);
                f.set(a,n==4?new KeyManager[0]:f.get(other));
            }
            try{
                a.begin();
                ok(a.grants==null&&a.state.equals("pc"));
                a.pending("status",null,null);
                ok(a.grants==null&&a.state.equals("phone"));
                a.pending("confirm",images,plan);
                ok((n==6||n==13)&&a.grants!=null&&a.until-Session.now()<=300000&&a.until-Session.now()>295000);
                if(n==13){
                    java.util.concurrent.FutureTask<Boolean> running=new java.util.concurrent.FutureTask<>(()->{
                        try{a.run(0,new org.json.JSONObject());return false;}
                        catch(IOException rejected){return true;}
                    });
                    new Thread(running).start();
                    ok(ctl.getInputStream().read()==3);
                    ok(a.end(true,new org.json.JSONObject()));
                    ok(running.get(5,java.util.concurrent.TimeUnit.SECONDS));
                    mark("PASS in-flight cancel acknowledged, late result rejected");
                    return;
                }
                ok(a.end(false,new org.json.JSONObject()));
                mark("PASS E09 M09 R09 AndroidKeyStore, D2-S1 only step zero, 300s decision, 120s execution, revoke");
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
    FingerprintDialog compare(Home a)throws Exception{
        Field f=Home.class.getDeclaredField("compare");f.setAccessible(true);
        return (FingerprintDialog)f.get(a);
    }
    void until(java.util.function.BooleanSupplier test){
        long end=Session.now()+10000;
        while(Session.now()<end){
            boolean[] yes={false};runOnMainSync(()->yes[0]=test.getAsBoolean());
            if(yes[0])return;
            SystemClock.sleep(70);
        }
        throw new AssertionError("state");
    }
    FingerprintDialog visible(Home a)throws Exception{
        FingerprintDialog[] out={null};
        until(()->{
            try{out[0]=compare(a);}catch(Exception e){throw new AssertionError(e);}
            return a.foreground&&out[0]!=null&&out[0].isShowing()&&out[0].getWindow().getDecorView().hasWindowFocus();
        });
        return out[0];
    }
    void safe(View v,String code){
        ok(!(v instanceof EditText));
        if(v instanceof TextView){
            String t=((TextView)v).getText().toString();
            ok(!t.contains(code)&&!t.contains("127.0.0.1")&&!t.contains("49523")&&!t.contains("qwen"));
        }
        if(v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++)safe(g.getChildAt(i),code);
        }
    }
    void capturePublic(Home a,FingerprintDialog d,String code,String peer){
        until(()->d.digest.isShown()&&d.digest.getWidth()>0&&d.digest.getText().toString().equals(PublicDigest.format(peer)));
        int[] xy=new int[2];int[] wh=new int[2];
        runOnMainSync(()->{
            safe(a.pane,code);safe(d.getWindow().getDecorView(),code);
            ok((d.getWindow().getAttributes().flags&SEC)==0);
            ok((a.getWindow().getAttributes().flags&SEC)!=0);
            d.digest.getLocationOnScreen(xy);wh[0]=d.digest.getWidth();wh[1]=d.digest.getHeight();
        });
        waitForIdleSync();
        android.graphics.Bitmap b=getUiAutomation().takeScreenshot();ok(b!=null);
        android.graphics.Bitmap pixels=b.copy(android.graphics.Bitmap.Config.ARGB_8888,false);
        int ink=0,light=0;
        for(int y=xy[1];y<Math.min(b.getHeight(),xy[1]+wh[1]);y++)
            for(int x=xy[0];x<Math.min(b.getWidth(),xy[0]+wh[0]);x++){
                int rgb=pixels.getPixel(x,y)&0xffffff;
                if(rgb==0x162c42)ink++;
                if(rgb==0xf4f8fb)light++;
            }
        b.recycle();pixels.recycle();
        ok(ink>100&&light>1000);mark("PASS visible fingerprint pixels without invitation");
    }
    void manual(Home a,Socket ctl,String code)throws Exception{
        byte[] bytes=new byte[64];new DataInputStream(ctl.getInputStream()).readFully(bytes);
        String peer=new String(bytes,US_ASCII);ok(peer.matches("[a-f0-9]{64}"));
        FingerprintDialog d=visible(a);
        View content=d.getWindow().getDecorView();
        capturePublic(a,d,code,peer);
        int initial=a.getResources().getConfiguration().orientation;
        runOnMainSync(()->a.setRequestedOrientation(initial==1?0:1));
        until(()->a.getResources().getConfiguration().orientation!=initial&&content.hasWindowFocus());
        ok(d==visible(a));mark("PASS pending rotation");
        runOnMainSync(()->a.setRequestedOrientation(initial==1?1:0));
        until(()->a.getResources().getConfiguration().orientation==initial&&content.hasWindowFocus());
        ok(d==visible(a));
        Cover cover=(Cover)startActivitySync(new Intent(getTargetContext(),Cover.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        waitText(cover,"Neutral task");until(()->!a.foreground);ok(cover.getTaskId()!=a.getTaskId());
        SystemClock.sleep(1200);
        runOnMainSync(cover::finishAndRemoveTask);
        ok(d==visible(a));capturePublic(a,d,code,peer);
        ok(!find(content,"Stimmt überein").isShown());
        mark("PASS second task and return before PC decision");
        long start=Session.now();
        Cover second=(Cover)startActivitySync(new Intent(getTargetContext(),Cover.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        waitText(second,"Neutral task");until(()->!a.foreground);
        Field aField=Home.class.getDeclaredField("active");aField.setAccessible(true);
        Session live=(Session)aField.get(a);
        Field count=Session.class.getDeclaredField("calls");count.setAccessible(true);
        int atStop=count.getInt(live);
        SystemClock.sleep(4100);
        ctl.getOutputStream().write(("JA "+peer).getBytes(US_ASCII));
        SystemClock.sleep(4400);
        ok(!a.foreground&&count.getInt(live)==atStop&&live.grants==null);
        mark("PASS stopped interval with no background polls or grants");
        ok(!find(content,"Stimmt überein").isShown());
        runOnMainSync(second::finishAndRemoveTask);
        ok(d==visible(a));
        until(()->find(content,"Stimmt überein").isShown());
        ok(Session.now()-start>=8000);
        capturePublic(a,d,code,peer);
        mark("PASS delayed PC approval while stopped");
        runOnMainSync(()->find(content,"Stimmt überein").performClick());
        waitText(a,"Freigeben");
        ok(!d.isShowing()&&(a.getWindow().getAttributes().flags&SEC)!=0);
        for(int i=0;i<7;i++){
            String prefix=(i+1)+" / 7";
            waitText(a,prefix);waitText(a,"Freigeben · ");
            ok((a.getWindow().getAttributes().flags&SEC)!=0);
            runOnMainSync(()->find(a.pane,"Freigeben · ").performClick());
            waitText(a,i==6?"7 Prüfungen beantwortet":(i+2)+" / 7");
            mark("PASS synthetic step "+i);
        }
        ok(find(a.pane,"Freigeben")==null);
        runOnMainSync(()->find(a.pane,"Widerrufen und beenden").performClick());
        until(()->a.hasWindowFocus()&&find(a.pane,"Widerruf bestätigt.")!=null);
        ActivityMonitor m=addMonitor(Report.class.getName(),null,false);
        runOnMainSync(()->find(a.pane,"Screenshot-Ansicht").performClick());
        Activity report=m.waitForActivityWithTimeout(10000);
        ok(report!=null);waitText(report,"WLAN-Test");
        String summary=report.getIntent().getStringExtra("summary");
        ok(summary.equals("Test beendet.\n\n7 von 7 Prüfungen beantwortet.\nWiderruf bestätigt. Geräteschlüssel gelöscht."));
        ok(report.getIntent().getExtras().size()==1&&!summary.contains(code)&&!summary.contains(peer));
        ok((report.getWindow().getAttributes().flags&SEC)==0);
        until(()->report.hasWindowFocus());
        waitForIdleSync();
        android.graphics.Bitmap image=getUiAutomation().takeScreenshot();ok(image!=null);
        android.graphics.Bitmap sample=image.copy(android.graphics.Bitmap.Config.ARGB_8888,false);
        int dark=0,light=0;
        for(int y=image.getHeight()/10;y<image.getHeight()/2;y+=2)
            for(int x=image.getWidth()/10;x<image.getWidth()*9/10;x+=2){
                int l=android.graphics.Color.green(sample.getPixel(x,y));
                if(l<100)dark++;
                if(l>175)light++;
            }
        ok(light>300&&dark>300);
        mark("PASS redacted seven-step report pixels "+image.getWidth()+"x"+image.getHeight());
        sample.recycle();image.recycle();removeMonitor(m);
        runOnMainSync(report::finish);waitForIdleSync();
        mark("PASS local decision and revoke without model call");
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
            if(n==12){manual(a,ctl,code);return;}
            if(n==14){
                byte[] peer=new byte[64];new DataInputStream(ctl.getInputStream()).readFully(peer);
                FingerprintDialog dialog=visible(a);
                ok(dialog.digest.getText().toString().equals(PublicDigest.format(new String(peer,US_ASCII))));
                ctl.getOutputStream().write(("JA "+new String(peer,US_ASCII)).getBytes(US_ASCII));
                // No phone approval. The short remaining decision lifetime must expire.
                until(()->find(dialog.getWindow().getDecorView(),"Stimmt überein").isShown());
                waitText(a,"Zeit abgelaufen.");
                ok(!dialog.isShowing()&&find(a.pane,"Freigeben")==null);
                mark("PASS remaining phone approval expired without grant");
            }else if(n!=8){
                visible(a);
                // Cancel only after the peer has confirmed the authenticated pending state.
                ok(ctl.getInputStream().read()==1);
            }
            ok((a.getWindow().getAttributes().flags&SEC)!=0);
            if(n==9){
                FingerprintDialog d=visible(a);
                runOnMainSync(()->find(d.getWindow().getDecorView(),"Abbrechen").performClick());
            }
            if(n==10){
                getUiAutomation().performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME);
                boolean[] paused={false};
                long end=SystemClock.elapsedRealtime()+800;
                do{
                    runOnMainSync(()->paused[0]=!a.foreground);
                    if(!paused[0])SystemClock.sleep(20);
                }while(!paused[0]&&SystemClock.elapsedRealtime()<end);
                ok(paused[0]);
                ok(compare(a)!=null);
                runOnMainSync(a::finish);
                until(a::isDestroyed);
                waitForIdleSync();
                mark("PASS background then explicit finish");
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
            ok(n==8?summary.contains("Serverfingerabdruck"):n==14?summary.contains("Zeit abgelaufen."):summary.contains("Kopplung beendet"));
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
            try(InputStream stream=getTargetContext().getAssets().open("plan.json")){
                ByteArrayOutputStream o=new ByteArrayOutputStream();int c;
                while((c=stream.read())!=-1)o.write(c);
                plan=new org.json.JSONArray(o.toString("UTF-8"));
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
            at=12;display(at);
            at=13;direct(at);
            at=14;display(at);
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
