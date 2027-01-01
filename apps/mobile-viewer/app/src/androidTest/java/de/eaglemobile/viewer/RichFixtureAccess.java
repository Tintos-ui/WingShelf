package de.eaglemobile.viewer;

import android.content.*;
import android.net.Uri;

/** Explicit shell-only test control, fixed target and synthetic URIs. */
public final class RichFixtureAccess extends BroadcastReceiver {
    @Override public void onReceive(Context context,Intent request){
        for(Uri uri:new Uri[]{RichFixture.GIF,RichFixture.PNG}){
            if("grant".equals(request.getAction()))
                context.grantUriPermission("de.eaglemobile.viewer",uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);
            else context.revokeUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);
        }
        setResultCode(71);
    }
}
