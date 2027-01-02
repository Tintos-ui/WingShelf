package de.eaglemobile.viewer;

import android.content.Context;
import java.io.File;
import java.io.IOException;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/** One review per explicit action. Keep the selected Choice in memory only. */
interface LocalResolver extends AutoCloseable {
    static boolean supports(String url) { return ResolverBackend.accepts(url); }
    static LocalResolver open(Context context, String url) throws IOException {
        if (!supports(url)) throw new IOException("Page resolver unavailable for this source");
        return ResolverBackend.create(context.getApplicationContext(), url);
    }
    final class Choice {
        final String page, mp4;
        Choice(String page, String mp4) { this.page = page; this.mp4 = mp4; }
    }
    Choice review() throws Exception;
    CaptureSource.Preview stage(Choice choice, File scratch, BooleanSupplier cancelled,
                                IntConsumer progress) throws IOException;
    @Override void close();
}
