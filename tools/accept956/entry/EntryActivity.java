package de.wingshelf.neutralcheck;

import android.app.Activity;
import android.content.*;
import android.os.*;
import android.text.*;
import android.text.method.PasswordTransformationMethod;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.util.Arrays;

/** Pre-connection editor. No disk, network, telemetry or Intent input. */
public abstract class EntryActivity extends Activity {
    static final long LIMIT=300000L;
    static final class Draft {
        int task;
        String ip="",status="",note="";
        Object route;
        char[] token=new char[0];
        long deadline;
        void forget(){
            Arrays.fill(token,'\0');token=new char[0];deadline=0;
        }
        void clear(){forget();ip=status=note="";route=null;}
    }
    // Single launcher task. Process death intentionally destroys the unsent code.
    private static Draft pending;
    private static final Handler timer=new Handler(Looper.getMainLooper());
    private Draft draft;
    private EditText ipInput,codeInput;
    private CheckBox reveal;
    private TextView count;
    private boolean changing;
    private final Runnable redrawExpiry=()->expire();
    protected LinearLayout pane;
    protected ScrollView scroll;
    protected TextView clock;
    protected boolean foreground;
    protected abstract Object validate(String ip)throws Exception;
    protected abstract String summary(Object route);
    protected abstract void recheck(Object route)throws Exception;
    protected abstract String reason(Exception failure);
    protected abstract void submit(Object route,String token);
    protected abstract void offline();
    protected int dp(int n){return (int)(n*getResources().getDisplayMetrics().density+.5);}
    protected void reset(){
        pane.removeAllViews();clock=null;scroll.scrollTo(0,0);
    }
    protected TextView line(String title,int size){
        TextView t=new TextView(this);t.setText(title);t.setTextSize(size);t.setTextColor(0xff162c42);
        t.setPadding(0,dp(6),0,dp(6));t.setSaveEnabled(false);pane.addView(t);return t;
    }
    protected void text(String s){line(s,16);}
    protected Button button(String label,Runnable run){
        Button b=new Button(this);b.setText(label);b.setAllCaps(false);b.setMinHeight(dp(52));
        b.setSaveEnabled(false);b.setFilterTouchesWhenObscured(true);
        b.setOnClickListener(v->{if(foreground&&b.getParent()==pane)run.run();});
        pane.addView(b);return b;
    }
    private EditText field(String label,boolean secret){
        line(label,16);
        EditText f=new EditText(this);f.setHint(secret?"64 Zeichen":"z. B. 192.168.1.20");
        f.setSaveEnabled(false);f.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        f.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS);
        f.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        f.setRawInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS|
            (secret?InputType.TYPE_TEXT_VARIATION_PASSWORD:InputType.TYPE_TEXT_VARIATION_URI));
        f.setTextSize(18);f.setTextColor(0xff102a42);f.setBackgroundColor(0xffe3eef8);
        f.setPadding(dp(10),dp(10),dp(10),dp(10));f.setMinHeight(dp(54));
        f.setFilterTouchesWhenObscured(true);
        if(secret){
            f.setTypeface(android.graphics.Typeface.MONOSPACE);f.setHorizontallyScrolling(false);
            f.setMinLines(3);f.setMaxLines(5);f.setTransformationMethod(PasswordTransformationMethod.getInstance());
        }
        pane.addView(f);return f;
    }
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        if(Build.VERSION.SDK_INT>=33)setRecentsScreenshotEnabled(false);
        scroll=new ScrollView(this);scroll.setBackgroundColor(0xfff4f8fb);
        pane=new LinearLayout(this);pane.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(pane);setContentView(scroll);
        scroll.setOnApplyWindowInsetsListener((v,i)->{
            android.graphics.Insets inset=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.ime());
            scroll.setPadding(dp(18),inset.top+dp(10),dp(18),inset.bottom+dp(18));return i;
        });
    }
    protected final void openEntry(){
        if(pending==null||pending.task!=getTaskId()){
            if(pending!=null)pending.clear();
            pending=new Draft();pending.task=getTaskId();
        }
        draft=pending;
        expire();
        if(draft.route==null)form();else codePage();
    }
    @Override protected void onResume(){
        super.onResume();foreground=true;expire();
        if(codeInput!=null)codeInput.setVisibility(View.VISIBLE);
    }
    @Override protected void onPause(){
        foreground=false;
        if(reveal!=null)reveal.setChecked(false);
        if(codeInput!=null)codeInput.setVisibility(View.INVISIBLE);
        super.onPause();
    }
    @Override protected void onDestroy(){
        if(isFinishing())discard();else detach();
        super.onDestroy();
    }
    private void detach(){
        timer.removeCallbacks(redrawExpiry);
        if(codeInput!=null){changing=true;codeInput.setText("");changing=false;}
        codeInput=ipInput=null;reveal=null;count=null;
    }
    private void discard(){
        detach();if(draft!=null){draft.clear();if(pending==draft)pending=null;draft=null;}
    }
    @Override public void onBackPressed(){
        if(draft!=null){
            if(draft.route!=null){backToIp();return;}
            discard();finishAndRemoveTask();return;
        }
        super.onBackPressed();
    }
    static String clean(CharSequence input){
        int a=0,b=input.length();
        while(a<b&&space(input.charAt(a)))a++;
        while(b>a&&space(input.charAt(b-1)))b--;
        return input.subSequence(a,b).toString();
    }
    private static boolean space(char c){return Character.isWhitespace(c)||Character.isSpaceChar(c);}
    private abstract static class Change implements TextWatcher{
        public void beforeTextChanged(CharSequence s,int a,int b,int c){}
        public void onTextChanged(CharSequence s,int a,int b,int c){}
    }
    protected final void form(){
        detach();reset();
        line("WLAN-Test · 1 von 2",23);
        text("Lokale Prüfung ohne Zeitlimit. Noch keine Verbindung zum PC.");
        ipInput=field("WLAN-Adresse des PCs · IPv4 ohne Port",false);
        ipInput.setText(draft.ip);
        TextView hint=line(draft.note,16);
        ipInput.addTextChangedListener(new Change(){
            public void afterTextChanged(Editable s){draft.ip=s.toString();draft.note="";hint.setText("");}
        });
        button("WLAN lokal prüfen",()->{
            try{
                Object route=validate(clean(draft.ip));
                String label=summary(route);
                draft.route=route;draft.status=label;draft.note="";
                codePage();
            }catch(Exception e){hint.setText(draft.note=reason(e));}
        });
        text("Nur drei Testbilder und feste Texte. Keine Bibliothek. TCP 49523 mit TLS 1.3.");
        button("Offline-Selbsttest",this::offline);
    }
    private void backToIp(){
        draft.route=null;draft.forget();draft.note="";form();
    }
    private void expire(){
        if(draft!=null&&draft.deadline!=0&&SystemClock.elapsedRealtime()>=draft.deadline){
            draft.forget();draft.note="Eingabe abgelaufen und gelöscht.";
            if(codeInput!=null){changing=true;codeInput.setText("");changing=false;updateCount();}
        }
    }
    private void schedule(){
        timer.removeCallbacks(redrawExpiry);
        if(draft.deadline==0)return;
        long left=Math.max(0,draft.deadline-SystemClock.elapsedRealtime());
        timer.postDelayed(redrawExpiry,left);
        final Draft target=draft;
        final long due=target.deadline;
        timer.postDelayed(()->{
            if(target.deadline==due&&SystemClock.elapsedRealtime()>=due){
                target.forget();target.note="Eingabe abgelaufen und gelöscht.";
            }
        },left+10);
    }
    private void updateCount(){
        String t=new String(draft.token);
        String status=t.isEmpty()?"":!t.matches("[a-zA-Z0-9_-]+")?" · Ungültiges Zeichen oder innerer Abstand":
            t.length()==64?" · Format stimmt":t.length()>64?" · Zu lang":" · Unvollständig";
        count.setText(t.length()+"/64"+status+(draft.note.isEmpty()?"":"\n"+draft.note));
    }
    private void codePage(){
        detach();reset();
        line("WLAN geprüft · 2 von 2",22);text(draft.status);
        text("Code direkt vom PC ablesen. Die Einladung gilt ab Erstellung fünf Minuten. Kein Codeversand im Chat.");
        codeInput=field("Einmalcode vom PC",true);
        codeInput.setText(draft.token,0,draft.token.length);
        count=line("",16);updateCount();schedule();
        codeInput.addTextChangedListener(new Change(){
            public void afterTextChanged(Editable s){
                if(changing)return;
                String t=clean(s);
                if(!t.contentEquals(s)){changing=true;s.replace(0,s.length(),t);changing=false;}
                long until=draft.deadline;
                draft.forget();draft.note="";
                if(!t.isEmpty()){
                    draft.token=t.toCharArray();draft.deadline=until==0?SystemClock.elapsedRealtime()+LIMIT:until;
                }
                updateCount();if(until==0||t.isEmpty())schedule();
            }
        });
        button("Code einfügen",()->{
            android.content.ClipboardManager clipboard=getSystemService(android.content.ClipboardManager.class);
            ClipData clip=clipboard.getPrimaryClip();
            CharSequence plain=clip!=null&&clip.getItemCount()==1?clip.getItemAt(0).getText():null;
            if(plain==null||plain.length()>4096||clean(plain).isEmpty()){
                draft.note="Ein einzelner kurzer Text ist erforderlich.";updateCount();return;
            }
            codeInput.setText(plain.toString());codeInput.setSelection(codeInput.length());
        });
        reveal=new CheckBox(this);reveal.setText("Code anzeigen");reveal.setSaveEnabled(false);reveal.setMinHeight(dp(48));
        reveal.setFilterTouchesWhenObscured(true);pane.addView(reveal);
        reveal.setOnCheckedChangeListener((v,show)->{
            int pos=codeInput.getSelectionStart();
            codeInput.setTransformationMethod(show?null:PasswordTransformationMethod.getInstance());
            codeInput.setSelection(Math.max(0,Math.min(pos,codeInput.length())));
        });
        text("Der Code bleibt privat. Nur das Vergleichsfenster und der bereinigte Bericht sind für Screenshots vorgesehen.");
        button("Einmalig koppeln",()->{
            expire();
            String token=new String(draft.token);
            if(!token.matches("[a-zA-Z0-9_-]{64}")){
                codeInput.setError("Genau 64 Zeichen aus A–Z, a–z, 0–9, - oder _ eingeben.");return;
            }
            Object route=draft.route;
            try{recheck(route);}catch(Exception e){backToIp();draft.note=reason(e);form();return;}
            getSystemService(InputMethodManager.class).hideSoftInputFromWindow(codeInput.getWindowToken(),0);
            discard();getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);submit(route,token);
        });
        button("Code löschen",()->codeInput.setText(""));
        button("Zurück zur PC-Adresse",this::backToIp);
    }
}
