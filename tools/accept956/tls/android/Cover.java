package de.wingshelf.neutralcheck;
public final class Cover extends android.app.Activity {
    @Override protected void onCreate(android.os.Bundle state){
        super.onCreate(state);
        android.widget.TextView label=new android.widget.TextView(this);
        label.setText("Neutral task");setContentView(label);
    }
}
