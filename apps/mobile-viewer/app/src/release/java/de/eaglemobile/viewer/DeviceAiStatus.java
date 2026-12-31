package de.eaglemobile.viewer;

import android.app.AlertDialog;

/** Information only. A phone library never inherits a paired PC library's grant. */
final class DeviceAiStatus {
    static android.app.Dialog openLab(MainActivity owner){return null;}
    private final AlertDialog dialog;
    DeviceAiStatus(MainActivity owner){
        dialog=new AlertDialog.Builder(owner).setTitle("Local AI · Not paired")
            .setMessage("This on-device library has no AI connection. Independent PC pairing is unavailable in this version. No files are sent.\n\nFor an authorized PC library, switch to that library and open Settings → Privacy → Local AI.")
            .setNegativeButton("Close",null).show();
    }
    void close(){dialog.dismiss();}
}
