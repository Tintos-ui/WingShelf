package de.eaglemobile.viewer;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.os.SystemClock;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.function.BooleanSupplier;
import static org.junit.Assert.*;

/** Test APK only. Synthetic testsrc2=160x96:rate=12 and sine=660:sample_rate=48000,
 * 2 seconds, libx264 baseline GOP 12 and mono AAC in MPEG-TS. */
final class StreamMuxLab {
    private static void dash(Context context) throws Exception {
        File output = File.createTempFile("dash", ".mp4", context.getCacheDir());
        android.content.res.AssetManager assets = InstrumentationRegistry.getInstrumentation().getContext().getAssets();
        try {
            java.net.URI address = java.net.URI.create("https://media.example/example.mpd");
            HlsVod.Fetch fetch = (uri, out, max, stop, progress) -> {
                assertEquals(address.getHost(), uri.getHost());
                try (InputStream in = assets.open(uri.getPath().substring(1))) {
                    byte[] bytes = new byte[4096];
                    int total = 0;
                    for (int n; (n = in.read(bytes)) != -1;) {
                        total += n;
                        assertTrue(total <= max);
                        out.write(bytes, 0, n);
                    }
                    return total;
                }
            };
            CaptureSource.Preview preview = WebVideo.stage(address, output, () -> false, n -> {}, fetch, null, () -> {});
            assertEquals("video/mp4", preview.mime);
            WebVideo.verify(output, () -> false);
            assertTrue(WebVideo.details(output, 2000, true).contains("Audio track"));
            decode(output, MediaFormat.MIMETYPE_VIDEO_AVC);
            decode(output, MediaFormat.MIMETYPE_AUDIO_AAC);
            File extended=File.createTempFile("extended-dash",".mp4",context.getCacheDir());
            try{
                CaptureSource.Preview longer=WebVideo.stageExtended(address,extended,()->false,n->{},fetch,null,()->{});
                assertEquals("video/mp4",longer.mime);
                WebVideo.verify(extended,()->false);
                assertTrue(WebVideo.details(extended,2000,true).contains("Audio track"));
                decode(extended,MediaFormat.MIMETYPE_VIDEO_AVC);
                decode(extended,MediaFormat.MIMETYPE_AUDIO_AAC);
            }finally{extended.delete();}
            // Replace the scratch copy with the audio-only track. It cannot be saved as video.
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(output)) {
                for (String name : new String[]{"init-1.m4s", "part-1-1.m4s", "part-1-2.m4s"})
                    fetch.get(address.resolve(name), out, 65536, () -> false, n -> {});
            }
            try {
                WebVideo.verify(output, () -> false);
                fail("Audio-only accepted as video");
            } catch (IOException expected) { }
        } finally {
            Files.deleteIfExists(output.toPath());
        }
    }

    static void run(Context context) throws Exception {
        dash(context);
        File input = File.createTempFile("stream", ".ts", context.getCacheDir());
        File output = new File(input.getPath() + ".mp4");
        try (InputStream asset = InstrumentationRegistry.getInstrumentation().getContext()
                .getAssets().open("stream-lab.ts")) {
            Files.copy(asset, input.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            byte[] original = Files.readAllBytes(input.toPath());
            assertEquals(50384, original.length);
            reject(input, output, () -> true);
            // Trigger cancellation after the output has been opened.
            reject(input, output, output::exists);
            StreamMux.convert(input, output, () -> false);
            assertArrayEquals(original, Files.readAllBytes(input.toPath()));
            decode(output, MediaFormat.MIMETYPE_VIDEO_AVC);
            decode(output, MediaFormat.MIMETYPE_AUDIO_AAC);
            assertTrue(output.delete());
            Files.write(input.toPath(), Arrays.copyOf(original, original.length - 1));
            reject(input, output, () -> false);
            byte[] damaged = original.clone();
            damaged[188 * 110 + 3] |= (byte) 0x80; // Transport scrambling.
            Files.write(input.toPath(), damaged);
            reject(input, output, () -> false);
            damaged = original.clone();
            damaged[188 * 70] = 0; // Missing sync byte.
            Files.write(input.toPath(), damaged);
            reject(input, output, () -> false);
            damaged = original.clone();
            damaged[188 * 21 + 3] ^= 1; // Broken AAC continuity counter.
            Files.write(input.toPath(), damaged);
            reject(input, output, () -> false);
            damaged = original.clone();
            damaged[188 * 2 + 17] = 0x24; // PMT announces HEVC rather than AVC.
            Files.write(input.toPath(), damaged);
            reject(input, output, () -> false);
            android.util.Log.i("StreamMuxLab", "AVC + AAC decoded, input intact, cancellation and invalid TS rejected");
        } finally {
            input.delete();
            output.delete();
        }
    }

    private static void reject(File input, File output, BooleanSupplier cancel) {
        try {
            StreamMux.convert(input, output, cancel);
            fail("Expected failure");
        } catch (IOException expected) {
            assertFalse(output.exists());
        }
    }

    static void decode(File file, String mime) throws IOException {
        MediaExtractor source = new MediaExtractor();
        MediaCodec codec = null;
        try {
            source.setDataSource(file.getAbsolutePath());
            assertEquals(2, source.getTrackCount());
            int index = mime.equals(source.getTrackFormat(0).getString(MediaFormat.KEY_MIME)) ? 0 : 1;
            MediaFormat format = source.getTrackFormat(index);
            assertEquals(mime, format.getString(MediaFormat.KEY_MIME));
            long duration = format.getLong(MediaFormat.KEY_DURATION);
            assertTrue(mime + " duration " + duration, duration >= 1_800_000 && duration <= 2_200_000);
            source.selectTrack(index);
            codec = MediaCodec.createDecoderByType(mime);
            codec.configure(format, null, null, 0);
            codec.start();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            long deadline = SystemClock.elapsedRealtime() + 10000;
            boolean sentEnd = false;
            boolean heardTone = false;
            int frames = 0;
            while (SystemClock.elapsedRealtime() < deadline) {
                int slot = sentEnd ? -1 : codec.dequeueInputBuffer(5000);
                if (slot >= 0) {
                    int size = source.readSampleData(codec.getInputBuffer(slot), 0);
                    if (size < 0) {
                        codec.queueInputBuffer(slot, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                        sentEnd = true;
                    } else {
                        codec.queueInputBuffer(slot, 0, size, source.getSampleTime(), 0);
                        source.advance();
                    }
                }
                int out = codec.dequeueOutputBuffer(info, 5000);
                if (out < 0) continue;
                if (info.size > 0) {
                    frames++;
                    if (mime.startsWith("audio/") && !heardTone) {
                        ByteBuffer pcm = codec.getOutputBuffer(out);
                        while (pcm.remaining() >= 2 && !heardTone) heardTone = Math.abs((int) pcm.getShort()) > 256;
                    }
                }
                codec.releaseOutputBuffer(out, false);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                    assertTrue(mime + " frames " + frames, frames >= (mime.startsWith("audio/") ? 85 : 22));
                    if (mime.startsWith("audio/")) assertTrue(heardTone);
                    return;
                }
            }
            fail("Decode timed out: " + mime);
        } finally {
            if (codec != null) codec.release();
            source.release();
        }
    }
}
