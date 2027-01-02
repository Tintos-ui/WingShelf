package de.eaglemobile.viewer;

import android.app.AlertDialog;
import android.os.Build;

/** Shared by the release and the instrumented gallery entry. No selection or grant. */
final class DeviceAiInfo {
    static AlertDialog open(MainActivity owner){
        Connection library=owner.activeLibrary();
        boolean supported=Build.VERSION.SDK_INT>=29;
        AlertDialog.Builder info=new AlertDialog.Builder(owner)
            .setTitle("Local AI · On this device")
            .setMessage(library.displayName()+"\n\nNo PC connected. No library data is shared.\n\n"+
                (supported?"Experimental USB check\nRequires an isolated Linux runner, Linux Ollama and a trusted USB tunnel. On Windows, WSL 2 also needs Linux Ollama. Windows Ollama alone cannot pair. Test a model without sending files.\n\n":
                 "The experimental USB check requires Android 10 or newer.\n\n")+
                "Auto Tagger for phone files is unavailable for inference in this release. Preview selected frames under Library & backup → Auto Tagger · Local preview. To use an authorized PC library, switch libraries first.")
            .setNeutralButton("Libraries",(d,w)->owner.librariesFromAi(library))
            .setNegativeButton("Close",null);
        if(supported)info.setPositiveButton("Test USB",(d,w)->owner.openVisionSetup(library));
        return info.show();
    }
    private DeviceAiInfo(){}
}
