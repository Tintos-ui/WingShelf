package de.wingshelf.neutralcheck;
import android.app.Activity;
import android.os.Bundle;

/** No socket, system network access, transport, credentials or real address. */
public final class EntryCheck extends EntryActivity {
    static volatile EntryCheck top;
    static volatile int pauses,stops,rechecks,submits;
    static final String IP="192.0.2.18";
    public static final class Cover extends Activity {
        static volatile Cover opened;
        public void onResume(){super.onResume();opened=this;}
    }
    @Override protected void onCreate(Bundle state){super.onCreate(state);openEntry();}
    @Override protected void onResume(){super.onResume();top=this;}
    @Override protected void onPause(){super.onPause();pauses++;}
    @Override protected void onStop(){super.onStop();stops++;}
    protected Object validate(String input){
        if(!IP.equals(input))throw new IllegalArgumentException();
        return IP;
    }
    protected String summary(Object address){return "UI fixture only";}
    protected String reason(Exception e){return "Network changed";}
    protected void recheck(Object address){rechecks++;throw new IllegalStateException();}
    protected void submit(Object address,String token){submits++;throw new AssertionError();}
    protected void offline(){throw new AssertionError();}
}
