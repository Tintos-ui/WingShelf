package de.wingshelf.neutralcheck;
import android.app.*;
import android.graphics.*;
import android.view.*;
import android.widget.*;

// The underlying Activity stays FLAG_SECURE. This opaque, non-editable
// window accepts only the public certificate SHA-256 and fixed labels.
final class FingerprintDialog extends Dialog {
    private final LinearLayout rows;
    private final ScrollView scroll;
    final TextView clock;
    final TextView digest;
    private final TextView title;
    private final TextView explanation;
    private final Button cancel;
    private final Button confirm;
    FingerprintDialog(Activity owner,String sha,Runnable abort,Runnable accept){
        super(owner,android.R.style.Theme_Material_Light_NoActionBar);
        if(!sha.matches("[a-f0-9]{64}"))throw new IllegalArgumentException();
        setCancelable(false);
        scroll=new ScrollView(owner);
        scroll.setBackgroundColor(0xfff4f8fb);
        rows=new LinearLayout(owner);
        rows.setOrientation(LinearLayout.VERTICAL);scroll.addView(rows);
        setContentView(scroll);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        int p=(int)(16*owner.getResources().getDisplayMetrics().density);
        scroll.setOnApplyWindowInsetsListener((v,i)->{
            Insets bars=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(p+bars.left,p+bars.top,p+bars.right,p+bars.bottom);return i;
        });
        title=line("Fingerabdruck vergleichen",22);
        clock=line("",15);
        digest=line(PublicDigest.format(sha),17);digest.setTypeface(Typeface.MONOSPACE);
        explanation=line("Hier und im PC-Fenster alle vier Zeilen vergleichen. Nur bei Übereinstimmung am PC JA wählen. Screenshot erlaubt. Nach dem PC-JA innerhalb von 60 Sekunden hierher zurückkehren. Noch keine Medien gesendet.",16);
        confirm=action("Stimmt überein",accept);confirm.setVisibility(View.GONE);
        cancel=action("Abbrechen",abort);
    }
    private TextView line(String text,int size){
        TextView t=new TextView(getContext());
        t.setTextColor(0xff162c42);t.setTextSize(size);t.setText(text);t.setSaveEnabled(false);
        t.setPadding(0,12,0,12);rows.addView(t);return t;
    }
    private Button action(String label,Runnable run){
        Button b=new Button(getContext());b.setText(label);b.setAllCaps(false);
        b.setSaveEnabled(false);b.setFilterTouchesWhenObscured(true);
        b.setOnClickListener(v->{if(isShowing()&&v.hasWindowFocus()&&v.isShown())run.run();});
        rows.addView(b);return b;
    }
    void busy(){
        confirm.setEnabled(false);
        clock.setText("Status wird geprüft …");
    }
    void approved(){
        confirm.setEnabled(true);
        title.setText("Gerät bestätigt?");
        explanation.setText("Nur bestätigen, wenn der Fingerabdruck am PC identisch war. Jeder weitere Vorgang benötigt eine eigene Freigabe.");
        cancel.setText("Kopplung abbrechen");confirm.setVisibility(View.VISIBLE);
    }
}
