package de.eaglemobile.viewer;

import android.app.AlertDialog;

/** Connection check only. A phone library never inherits a paired PC library's grant. */
final class DeviceAiStatus {
    static android.app.Dialog openLab(MainActivity owner){return null;}
    private final AlertDialog dialog;
    DeviceAiStatus(MainActivity owner){
        dialog=DeviceAiInfo.open(owner);
    }
    void close(){dialog.dismiss();}
}
