package de.wingshelf.neutralcheck;
import android.app.*;
import android.os.*;
import android.content.*;
import android.widget.*;
import android.view.*;
import java.util.function.BooleanSupplier;
import static de.wingshelf.neutralcheck.EntryCheck.*;

public final class EntryRun extends Instrumentation {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public void onCreate(Bundle b){super.onCreate(b);start();}
    private void step(String value){
        Bundle out=new Bundle();out.putString("step",value);sendStatus(1,out);
    }
    private void until(BooleanSupplier condition){
        long end=SystemClock.elapsedRealtime()+20000;
        while(SystemClock.elapsedRealtime()<end){
            boolean[] ok={false};runOnMainSync(()->ok[0]=condition.getAsBoolean());
            if(ok[0])return;
            SystemClock.sleep(125);
        }
        throw new AssertionError();
    }
    private void ui(Runnable work){
        until(()->top!=null&&top.foreground&&top.hasWindowFocus());
        Throwable[] error={null};
        runOnMainSync(()->{try{work.run();}catch(Throwable t){error[0]=t;}});
        if(error[0]!=null)throw new AssertionError(error[0]);
        waitForIdleSync();
    }
    private TextView label(String text){
        for(int i=0;i<top.pane.getChildCount();i++){
            View v=top.pane.getChildAt(i);
            if(v instanceof TextView&&((TextView)v).getText().toString().startsWith(text))return (TextView)v;
        }
        throw new AssertionError();
    }
    private EditText field(){
        for(int i=0;i<top.pane.getChildCount();i++){
            View v=top.pane.getChildAt(i);
            if(v instanceof EditText)return (EditText)v;
        }
        throw new AssertionError();
    }
    private void press(String name){check(label(name).performClick());}
    private void away(){
        int before=stops;Cover.opened=null;
        ui(()->top.startActivity(new Intent(top,Cover.class)));
        until(()->Cover.opened!=null&&Cover.opened.hasWindowFocus()&&stops>before&&!top.foreground);
        runOnMainSync(()->Cover.opened.finish());
        until(()->top.foreground&&top.hasWindowFocus());
    }
    private void rotate(){
        EntryCheck old=top;
        ui(()->old.recreate());
        until(()->top!=old&&top.foreground&&top.hasWindowFocus());
    }
    public void onStart(){
        Bundle out=new Bundle();
        try{
            startActivitySync(new Intent(getTargetContext(),EntryCheck.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            String token=String.join("",java.util.Collections.nCopies(8,"Qq3A_-2z"));
            ui(()->{check(Build.VERSION.SDK_INT==37);field().setText(IP);});
            away();rotate();
            ui(()->{
                check(field().getText().toString().equals(IP));press("WLAN lokal prüfen");label("UI fixture");
                check((top.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE)==0);
            });
            step("IP preserved after stop and recreation, screenshots permitted");
            away();
            ui(()->{
                label("Einmalcode vom PC");check(!field().isSaveEnabled());
                ClipboardManager cm=top.getSystemService(ClipboardManager.class);
                cm.setPrimaryClip(ClipData.newPlainText("fixture"," \n"+token+"\u00a0\r\n"));
                press("Code einfügen");cm.clearPrimaryClip();
                check(field().getText().toString().equals(token));label("64/64 · Format stimmt");
                check(field().getTransformationMethod()!=null);
                label("Code anzeigen").performClick();check(field().getTransformationMethod()==null);
            });
            until(()->field().getLayout()!=null&&field().getLayout().getText().toString().equals(token));
            step("synthetic clipboard, edge whitespace, visible exact 64 characters");
            away();rotate();
            ui(()->{
                label("UI fixture");label("64/64");check(field().getTransformationMethod()!=null);
                check(field().getText().toString().equals(token));
                field().setText(token.substring(1));label("63/64");press("Einmalig koppeln");check(rechecks==0);
                field().setText("A B"+token.substring(3));label("64/64 · Ungültiges");press("Einmalig koppeln");check(rechecks==0);
                field().setText(token+"A");label("65/64");press("Einmalig koppeln");check(rechecks==0);
                field().setText(token);press("Einmalig koppeln");
                check(rechecks==1&&submits==0);label("Network changed");
                check(field().getText().toString().equals(IP));press("WLAN lokal prüfen");label("0/64");
                field().setText(token);press("Code löschen");check(field().length()==0);
            });
            step("masked resume, no loss after recreate, invalid paste blocked, route rechecked and cleared");
            ui(()->top.finishAndRemoveTask());
            out.putString("result","ENTRY_UI_PASS");finish(Activity.RESULT_OK,out);
        }catch(Throwable t){
            for(Throwable cause=t;cause!=null;cause=cause.getCause()){
                step(cause.getClass().getSimpleName());
                for(StackTraceElement frame:cause.getStackTrace())if(frame.getClassName().contains("neutralcheck"))step(frame.toString());
            }
            out.putString("result","ENTRY_UI_FAILED");finish(Activity.RESULT_CANCELED,out);
        }
    }
}
