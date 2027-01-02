package de.wingshelf.neutralcheck;
import android.app.Activity;
import android.graphics.*;
import android.net.*;
import android.os.*;
import android.text.*;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.io.*;
import java.nio.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;
import static de.wingshelf.neutralcheck.NeutralApproval.check;

public final class Home extends EntryActivity {
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final List<byte[]> jpeg=new ArrayList<>();
    private final JSONObject pins=new JSONObject();
    private JSONArray plan;
    private ConnectivityManager cm;
    private Session active;
    private FingerprintDialog compare;
    private boolean pairing,exchanging,cancelling;
    private long lastProbe;
    private int resumeEpoch;
    private final Runnable poll=()->{
        Session s=active;
        if(s!=null&&pairing&&foreground&&!exchanging&&!cancelling&&!"invite".equals(s.state))
            exchange(s,"status");
    };
    private void schedule(Session s){
        ui.removeCallbacks(poll);
        if(pairing&&live(s)&&!exchanging&&!cancelling&&!"invite".equals(s.state))
            ui.postDelayed(poll,Math.max(0,lastProbe+3000-Session.now()));
    }
    private void cancelPending(Session s){
        if(!pairing||active!=s||!foreground)return;
        cancelling=true;
        if(compare!=null)compare.busy();
        if(!exchanging)exchange(s,"cancel");
    }
    private void exchange(Session s,String op){
        if(active!=s||exchanging||!pairing||!foreground)return;
        ui.removeCallbacks(poll);exchanging=true;
        int epoch=resumeEpoch;
        if(compare!=null&&!"status".equals(op))compare.busy();
        if("begin".equals(op)||"status".equals(op))lastProbe=Session.now();
        worker.execute(()->{
            try{
                if("begin".equals(op))s.begin();else s.pending(op,jpeg,plan);
                ui.post(()->{
                    if(active!=s)return;
                    exchanging=false;
                    if("cancel".equals(op)){stop(false,"Kopplung beendet. PC-Abbruch bestätigt.");return;}
                    if(s.grants!=null){
                        if(cancelling||!foreground||epoch!=resumeEpoch){stop(true,"Aktivierung unterbrochen.");return;}
                        dismissCompare();stage=0;review(s);return;
                    }
                    if(cancelling){exchange(s,"cancel");return;}
                    if(epoch==resumeEpoch)showCompare(s);
                    // Once the PC accepted, waiting is local. Two continuous 300 s
                    // poll loops would exceed the bridge's 180-connection cap.
                    // On resume always revalidate remotely before enabling consent.
                    if(epoch!=resumeEpoch||!"phone".equals(s.state))schedule(s);
                });
            }catch(Exception e){
                String safe=s.diagnostic(e);
                ui.post(()->{if(active==s)stop(false,"Kopplung fehlgeschlagen. "+safe);});
            }
        });
    }
    private void dismissCompare(){
        if(compare!=null){compare.dismiss();compare=null;}
        ui.removeCallbacks(poll);pairing=false;
    }
    private void showCompare(Session s){
        if(!pairing||!live(s)||s.ticket==null)return;
        try{s.valid(false);}catch(Exception ex){stop(false,"WLAN geändert. Test gestoppt.");return;}
        if(compare==null){
            compare=new FingerprintDialog(this,s.ticket.fingerprint,()->{
                cancelPending(s);
            },()->{
                if(!live(s)||exchanging||cancelling||!"phone".equals(s.state)||Session.now()>=s.leftUntil)return;
                try{s.valid(false);}catch(Exception ex){stop(false,"WLAN geändert. Test gestoppt.");return;}
                exchange(s,"confirm");
            });
            compare.show();
        }
        if("phone".equals(s.state)&&!exchanging&&!cancelling)compare.approved();
        countdown(s);
    }
    private void countdown(Session s){
        if(compare==null||!foreground)return;
        long left=(s.leftUntil-Session.now()+999)/1000;
        String phase="phone".equals(s.state)?"Telefon bestätigen":"resume".equals(s.state)?"PC bestätigt":"Warten auf PC-JA";
        compare.clock.setText(cancelling?"Abbruch läuft …":left<=0?"Status wird geprüft …":phase+" · noch "+left+" s");
    }
    @Override protected void onResume(){
        super.onResume();
        Session s=active;
        if(!pairing||s==null)return;
        try{s.valid(false);}catch(Exception expired){stop(false,"Zeit oder WLAN ungültig.");return;}
        if(cancelling){cancelPending(s);return;}
        if("invite".equals(s.state)&&!exchanging&&s.ticket!=null)exchange(s,"begin");
        else schedule(s);
    }
    private boolean working,ending;
    private int stage;
    private float[] caption;
    private String last="";
    private static final String[] names={"Modellprofile prüfen","Bildmodell laden","Ein Bild analysieren","Zwei Bilder analysieren","Beschreibung einbetten","Suchanfrage vergleichen","Testfrage beantworten"};
    private byte[] asset(String name)throws Exception{
        try(InputStream in=getAssets().open(name);ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] b=new byte[2048];for(int n;(n=in.read(b))>0;){out.write(b,0,n);check(out.size()<=8192);}
            return out.toByteArray();
        }
    }
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        cm=getSystemService(ConnectivityManager.class);
        try{
            plan=new JSONArray(new String(asset("plan.json"),"UTF-8"));
            for(int n=1;n<7;n++){JSONObject p=plan.getJSONObject(n);pins.put(p.getString("role"),p.getJSONObject("model"));}
            check(pins.length()==3);
            for(String name:new String[]{"still.jpg","motion-1.jpg","motion-2.jpg"})jpeg.add(asset(name));
            Session.purge();
            openEntry();
        }catch(Exception e){text("Selbstprüfung fehlgeschlagen. App entfernen.");}
    }
    @Override public void onPause(){
        super.onPause();
        if(pairing){resumeEpoch++;ui.removeCallbacks(poll);if(compare!=null)compare.busy();}
        if(active!=null&&!pairing)stop(true,"Test unterbrochen. Widerruf am PC prüfen.");
    }
    @Override public void onDestroy(){dismissCompare();if(active!=null){active.close();active=null;}worker.shutdownNow();super.onDestroy();}
    @Override protected Object validate(String ip)throws Exception{return PrivateWifi.checkSelection(cm,ip);}
    @Override protected String summary(Object route){
        PrivateWifi wifi=(PrivateWifi)route;
        return "Telefon  "+wifi.local.getHostAddress()+"\nPC  "+wifi.peer.getHostAddress()+"   TCP 49523";
    }
    @Override protected void recheck(Object route)throws Exception{((PrivateWifi)route).recheck(cm);}
    @Override protected String reason(Exception e){
        if(e instanceof NeutralApproval.Blocked)return e.getMessage()+" Keine Verbindung gestartet.";
        if(e instanceof SecurityException)return "W13 · Android verweigert die lokale Netzprüfung.";
        return "W14 · Netzprüfung fehlgeschlagen. Kein Verbindungsversuch.";
    }
    @Override protected void submit(Object route,String token){start((PrivateWifi)route,token);}
    @Override protected void offline(){selfTest();}
    private void selfTest(){
        reset();text("Prüfe Schlüssel und feste Testdaten …");
        worker.execute(()->{
            Session trial=new Session(cm,null);
            boolean good=false;
            try{
                trial.prepare(android.util.Base64.encodeToString(new byte[48],11));
                check(trial.ticket.fingerprint.length()==64);
                check(NeutralApproval.sha(jpeg.get(0)).equals("6b5f18e959e34b93d4d5c17f7d89aa2f91296bf5ba75929112f21f0a70f9286c"));
                check(NeutralApproval.sha(jpeg.get(1)).equals("450584736b1f51d45075aef64d2cb726ab67acdebeb31a4a42088f08fc0fae58"));
                check(NeutralApproval.sha(jpeg.get(2)).equals("a4d71f1e7128e07af623282f40fb3cea58274a28e8f14ab6b3e249ec36d9e6fb"));
                trial.close();good=trial.removed();
            }catch(Exception e){trial.close();}
            boolean passed=good;
            ui.post(()->{if(isDestroyed()||isFinishing()||active!=null)return;
                reset();text(passed?"Offline-Prüfung bestanden · 3 JPEGs, P-256, Schlüssel gelöscht. Kein Netzwerk.":"Offline-Prüfung fehlgeschlagen.");
                if(passed)button("Zurück",this::form);
            });
        });
    }
    private boolean live(Session s){return active==s&&foreground&&!ending&&Session.now()<s.until&&!s.closed;}
    private void tick(Session s){
        if(active!=s)return;
        if((!pairing&&!foreground)||ending||s.closed||Session.now()>=s.until){stop(false,"Zeit abgelaufen. PC-Status prüfen.");return;}
        try{s.valid(false);}catch(Exception e){stop(false,"WLAN geändert. Test gestoppt. Am PC beenden.");return;}
        if(clock!=null)clock.setText(s.net.peer.getHostAddress()+" · TCP 49523 · "+((s.until-Session.now()+999)/1000)+" s");
        countdown(s);
        ui.postDelayed(()->tick(s),500);
    }
    private void header(Session s,String title){
        reset();line(title,22);clock=line(s.net.peer.getHostAddress()+" · TCP 49523",15);
    }
    private void start(PrivateWifi wifi,String token){
        Session s=new Session(cm,wifi);active=s;pairing=true;exchanging=cancelling=false;working=false;last="";caption=null;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        reset();line("Geräteschlüssel wird erstellt",22);button("Abbrechen",()->stop(false,"Kopplung beendet."));
        tick(s);
        worker.execute(()->{
            try{
                s.valid(false);s.prepare(token);s.valid(false);
                ui.post(()->{if(active==s&&"invite".equals(s.state))exchange(s,"begin");});
            }catch(Exception e){
                String safe=s.diagnostic(e);
                ui.post(()->{if(active==s)stop(false,"Kopplung fehlgeschlagen. "+safe);});
            }
        });
    }
    private void model(JSONObject p)throws Exception{
        JSONObject m=p.getJSONObject("model");
        text(p.getString("role")+"  ·  "+m.getString("name"));
        line("SHA-256  "+m.getString("digest")+"\nProfil  "+m.getString("version"),12).setTypeface(Typeface.MONOSPACE);
    }
    private void picture(int i){
        byte[] data=jpeg.get(i);ImageView image=new ImageView(this);
        image.setImageBitmap(BitmapFactory.decodeByteArray(data,0,data.length));
        image.setContentDescription("Testbild "+(i+1));
        pane.addView(image,-1,dp(88));
    }
    private void review(Session s){
        if(!live(s))return;
        try{
            int n=stage;
            header(s,n==7?"7 Prüfungen beantwortet":(n+1)+" / 7   "+names[n]);
            if(n<7){
                text("Nur dieser Schritt · 5 Minuten zum Prüfen · bis zu 120 Sekunden Ausführung. Ab hier beendet ein App-Wechsel die Probe.");
                JSONObject p=plan.getJSONObject(n);
                if(n==0)text("Nur Modellliste abrufen. Kein Bild oder Text.");
                else model(p);
                if(n==1)text("Vision-Modell lokal laden. Kein Bild.");
                if(n==2)picture(0);
                if(n==3){picture(1);picture(2);}
                if(n==6)text("S1   A green triangle on white.\nS2   A purple star on yellow.");
                if(n>=4)text(p.getString("text"));
                button("Freigeben · "+names[n],()->launch(s,n));
            }
            button("Widerrufen und beenden",()->stop(true,"Test beendet."));
            if(!last.isEmpty()){
                line("Vorheriges Ergebnis",19);
                text(last);
            }
        }catch(Exception e){stop(true,"Profil ungültig.");}
    }
    private static float[] vector(JSONObject reply)throws Exception{
        byte[] b=java.util.Base64.getDecoder().decode(reply.getJSONObject("result").getString("f32le"));
        float[] v=new float[1024];ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(v);return v;
    }
    private String describe(int n,JSONObject reply)throws Exception{
        StringBuilder out=new StringBuilder(names[n]+" · "+active.net.peer.getHostAddress()+":49523\n");
        if(n==0){
            for(int i=0;i<3;i++){
                JSONObject slot=reply.getJSONArray("result").getJSONObject(i);
                out.append(slot.getString("role")+" · "+slot.getJSONObject("model").getString("name")+"\n");
            }
            return out+"Alle drei Profile stimmen überein.";
        }
        JSONObject model=reply.getJSONObject("model");
        out.append(reply.getString("role")+" · "+model.getString("name")+"\n"+model.getString("digest")+"\n");
        if(n==1)return out+"Laden bestätigt.";
        JSONObject r=reply.getJSONObject("result");
        if(n==2||n==3)return out+r.getString("title")+"\n"+r.getString("description")+"\n"+r.getJSONArray("tags").join(", ");
        if(n==4){caption=vector(reply);return out+"1024 Werte · Norm geprüft";}
        if(n==5){
            float[] query=vector(reply);
            double score=0;for(int i=0;i<1024;i++)score+=caption[i]*(double)query[i];
            Arrays.fill(caption,0);caption=null;
            return out+String.format(Locale.ROOT,"Textvergleich · Kosinus %.4f. Nur ein Beispiel.",score);
        }
        return out+r.getString("answer")+"\nQuelle "+r.getString("source")+" · Erwartet wird der violette Stern aus S2.";
    }
    private void launch(Session s,int n){
        if(!live(s)||working||stage!=n)return;
        working=true;header(s,names[n]);
        text("Auf Antwort des PCs warten …");
        button("Abbrechen und widerrufen",()->stop(true,"Abgebrochen."));
        worker.execute(()->{
            try{
                JSONObject response=s.run(n,pins);
                ui.post(()->{
                    if(!live(s)||stage!=n)return;
                    working=false;
                    try{s.valid(false);last=describe(n,response);stage++;review(s);}
                    catch(Exception e){stop(true,"Antwort verworfen.");}
                });
            }catch(Exception e){ui.post(()->{if(active==s)stop(true,"Auftrag fehlgeschlagen oder Antwort abgelehnt. Keine Ersatzmodelle.");});}
        });
    }
    private void stop(boolean request,String why){
        Session s=active;if(s==null)return;
        active=null;dismissCompare();ending=true;s.stopping=true;
        boolean cancel=working;working=false;
        if(caption!=null)Arrays.fill(caption,0);caption=null;
        final int completed=stage;
        String result=stage==7&&request?last:"";last="";stage=0;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        reset();text("Sitzung wird beendet …");
        if(!request)s.close();
        ui.postDelayed(()->{if(!s.closed)s.close();},12000);
        new Thread(()->{
            boolean ack=request&&s.end(cancel,pins);
            boolean removed=false;try{removed=s.removed();}catch(Exception ignored){}
            String message=(ack?"Widerruf bestätigt.":"Widerruf am PC prüfen. Falls aktiv, dort Strg+C drücken.")+
                (removed?" Geräteschlüssel gelöscht.":" Schlüsselstatus unklar. Test-App deinstallieren.");
            ui.post(()->{
                ending=false;
                if(isDestroyed()||isFinishing())return;
                reset();line(why,22);text(message);
                if(!result.isEmpty())text(result);
                // Keep the reply in this secure window. Send only the local phase,
                // completed step count, revoke outcome and key status to Report.
                final String summary=why+"\n\n"+completed+" von 7 Prüfungen beantwortet.\n"+message;
                button("Screenshot-Ansicht",()->{
                    startActivity(new android.content.Intent(this,Report.class)
                        .putExtra("summary",summary));
                    finish();
                });
                text("PC-Port und Modellstatus prüfen. Test-App anschließend deinstallieren.");
                button("Schließen",this::finishAndRemoveTask);
            });
        },"Cleanup").start();
    }
}
