package de.eaglemobile.viewer;

import android.app.AlertDialog;

/** Information only. A phone library never inherits a paired PC library's grant. */
final class DeviceAiStatus {
    static android.app.Dialog openLab(MainActivity owner){return null;}
    private final AlertDialog dialog;
    DeviceAiStatus(MainActivity owner){
        Connection library=owner.activeLibrary();
        dialog=new AlertDialog.Builder(owner).setTitle("Local AI · Not paired")
            .setMessage(owner.activeLibrary().displayName()+"\nOn this device · No AI connection. No files are sent.\n\nIndependent pairing requires an authenticated PC and verified local-only execution. Setup is unavailable in this version.\n\nFor an authorized PC library, switch to that library and open Local AI from its gallery menu.")
            .setNeutralButton("Libraries",(d,w)->owner.librariesFromAi(library))
            .setNegativeButton("Close",null).show();
    }
    void close(){dialog.dismiss();}
}
