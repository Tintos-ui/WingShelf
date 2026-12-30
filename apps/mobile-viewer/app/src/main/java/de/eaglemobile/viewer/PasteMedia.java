package de.eaglemobile.viewer;

import android.app.AlertDialog;
import android.content.*;
import android.net.Uri;
import android.os.Build;
import android.view.*;
import android.widget.*;
import java.util.Locale;

/** Explicit paste, keyboard commits and drop all enter the regular import review. */
final class PasteMedia {
    private final DeviceLibraries libraries;
    private final MainActivity owner;
    private final Connection scope;
    private AlertDialog dialog;
    private EditText field;

    PasteMedia(DeviceLibraries libraries) {
        this.libraries=libraries;
        owner=libraries.a;
        scope=owner.activeLibrary();
    }

    void open() {
        field=owner.edit("Paste a media file or HTTPS link","");
        field.setSingleLine(false);
        field.setMinLines(2);
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        if (Build.VERSION.SDK_INT>=31) {
            field.setOnReceiveContentListener(new String[]{"image/*","video/*","text/plain","text/uri-list"},(v,payload)->{
                if (!receive(payload.getClip(),payload)) return payload;
                return null;
            });
        }
        dialog=new AlertDialog.Builder(owner).setTitle("Paste media")
            .setMessage("Use Paste or your keyboard’s clipboard. A still image stays a still image. Links open in Web capture for review.")
            .setView(field).setNegativeButton("Cancel",null)
            .setNeutralButton("Review link",null).setPositiveButton("Paste",null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            try {
                ClipboardManager clipboard=owner.getSystemService(ClipboardManager.class);
                if (clipboard!=null && receive(clipboard.getPrimaryClip(),null)) return;
            } catch (RuntimeException denied) { /* revoked provider or empty clipboard */ }
            field.setError("Copy an image, video or HTTPS link first.");
        });
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{
            if (!link(field.getText().toString().trim())) field.setError("Enter a public HTTPS link.");
        });
        field.requestFocus();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
    }
    private boolean link(String value) {
        if (value==null || value.length()>4096 || !value.toLowerCase(Locale.ROOT).startsWith("https://")
            || scope!=owner.activeLibrary() || !dialog.isShowing()) return false;
        try { CaptureSource.checked(value); } catch (Exception invalid) { return false; }
        dialog.dismiss();
        libraries.capture(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,value));
        return true;
    }
    private boolean receive(ClipData data,Object grant) {
        if (scope!=owner.activeLibrary() || !dialog.isShowing() || data==null
            || data.getItemCount()<1 || data.getItemCount()>500) return false;
        ClipData media=null;
        for(int i=0;i<data.getItemCount();i++){
            ClipData.Item item=data.getItemAt(i);
            Uri uri=item.getUri();
            if(uri!=null && "content".equals(uri.getScheme())){
                if(media==null)media=ClipData.newRawUri("Selected media",uri);
                else media.addItem(new ClipData.Item(uri));
            }
        }
        if(media==null) {
            ClipData.Item item=data.getItemAt(0);
            return link(item.getUri()!=null?item.getUri().toString():
                item.getText()==null?null:item.getText().toString().trim());
        }
        Intent request=new Intent();
        request.setClipData(media);
        dialog.dismiss();
        libraries.receive(request,false,grant);
        return true;
    }
}
