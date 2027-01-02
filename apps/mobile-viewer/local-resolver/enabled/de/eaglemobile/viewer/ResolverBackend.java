package de.eaglemobile.viewer;

import android.content.Context;
import android.os.Looper;
import java.io.*;
import java.net.URI;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

final class ResolverBackend implements LocalResolver {
    private final Context context;
    private final String page;
    private final ResolverTransport transport = new ResolverTransport();
    private final AtomicBoolean started = new AtomicBoolean(), consumed = new AtomicBoolean();
    private volatile ResolverWorker.Token token;
    private volatile Choice offered;

    static boolean accepts(String url) {
        return android.os.Process.is64Bit() && ResolverTransport.page(url);
    }
    static LocalResolver create(Context context, String page) {
        return new ResolverBackend(context, page);
    }
    private ResolverBackend(Context context, String page) {
        this.context = context;
        this.page = page;
    }
    private static void worker() throws IOException {
        if (Looper.myLooper() == Looper.getMainLooper()) throw new IOException("Worker required");
    }
    public Choice review() throws Exception {
        worker();
        if (!started.compareAndSet(false,true)) throw new IOException("Already reviewed");
        try {
            token = new ResolverWorker.Token();
            String url = transport.select(context,page,true,token);
            transport.poll();
            return offered = new Choice(page,url);
        } catch (Exception | LinkageError failure) {
            close();
            throw new IOException("Cannot resolve this public page", failure);
        }
    }
    public CaptureSource.Preview stage(Choice choice, File scratch, BooleanSupplier cancelled,
                                       IntConsumer progress) throws IOException {
        worker();
        if (choice == null || choice != offered || !consumed.compareAndSet(false,true))
            throw new IOException("Review expired or mismatched");
        try {
            File target = scratch.getCanonicalFile();
            if (!scratch.getAbsoluteFile().equals(target) || !target.isFile() || target.length()!=0 ||
                !target.getPath().startsWith(new File(context.getCacheDir(),"media-tools").getCanonicalPath()+File.separator))
                throw new IOException("Fresh cache file required");
            BooleanSupplier stop = () -> transport.stopped() || cancelled.getAsBoolean();
            if (stop.getAsBoolean()) throw new InterruptedIOException();
            byte[] body = transport.preview(choice.mp4);
            if (stop.getAsBoolean()) throw new InterruptedIOException();
            CaptureSource.Preview preview = CaptureSource.read(URI.create(choice.mp4),"video/mp4",
                body.length,new ByteArrayInputStream(body),target,stop,progress);
            if (!preview.links.isEmpty() || target.length()!=body.length || stop.getAsBoolean())
                throw new IOException("Incomplete preview");
            return preview;
        } finally { close(); }
    }
    public void close() {
        ResolverWorker.Token current = token;
        if (current != null) current.cancel();
        transport.close();
    }
}
