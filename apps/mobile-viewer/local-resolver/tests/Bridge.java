package de.eaglemobile.viewer;

import android.app.Activity;
import java.io.IOException;
import java.util.Collections;
import java.util.concurrent.Executor;

/** Compile example only. The caller owns dialog lifecycle and cancellation. */
final class Bridge {
    static WebCapture afterExplicitChoice(Activity owner, OfflineStore library, Executor io,
            Runnable saved, LocalResolver session, LocalResolver.Choice choice) {
        CaptureSource.Item item = new CaptureSource.Item(choice.mp4,choice.page,"","");
        WebCapture.Transfer transfer = (uri,file,stop,progress) -> {
            if (!choice.mp4.equals(uri.toASCIIString())) {
                session.close();
                throw new IOException("Link changed. Request a new review.");
            }
            return session.stage(choice,file,stop,progress);
        };
        WebCapture sheet = WebCapture.review(owner,library,io,saved,
            Collections.singletonList(item),0,transfer);
        if (sheet == null) session.close();
        return sheet;
    }
}
