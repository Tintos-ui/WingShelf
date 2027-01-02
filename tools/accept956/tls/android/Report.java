package de.wingshelf.neutralcheck;
import android.app.Activity;
import android.os.*;
import android.widget.*;

/** A fresh, non-exported window for sanitized terminal status only. */
public final class Report extends Activity {
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        if(Build.VERSION.SDK_INT>=33)setRecentsScreenshotEnabled(false);
        ScrollView scroll=new ScrollView(this);
        LinearLayout box=new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad=(int)(24*getResources().getDisplayMetrics().density);
        box.setPadding(pad,pad*2,pad,pad*2);
        TextView t=new TextView(this);
        t.setTextSize(19);
        t.setText("WLAN-Test · Diagnose\n\n"+getIntent().getStringExtra("summary")
            +"\n\nPC-Port und Modellstatus prüfen. Test-App anschließend deinstallieren.");
        box.addView(t);
        Button done=new Button(this);
        done.setText("Schließen");
        done.setOnClickListener(v->finishAndRemoveTask());
        box.addView(done);
        scroll.addView(box);
        setContentView(scroll);
    }
}
