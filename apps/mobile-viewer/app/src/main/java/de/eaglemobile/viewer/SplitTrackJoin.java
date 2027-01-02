package de.eaglemobile.viewer;

import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.net.Uri;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.FileDataSource;
import androidx.media3.exoplayer.MediaExtractorCompat;
import androidx.media3.extractor.mp4.FragmentedMp4Extractor;
import androidx.media3.extractor.text.SubtitleParser;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.util.function.BooleanSupplier;

import static de.eaglemobile.viewer.ClearFragments.check;
import static de.eaglemobile.viewer.ClearFragments.poll;

/** Join validated single-period fragments from separate private scratch files. */
@androidx.annotation.OptIn(markerClass = UnstableApi.class)
public final class SplitTrackJoin {
    private static final String VIDEO = MediaFormat.MIMETYPE_VIDEO_AVC;
    private static final String AUDIO = MediaFormat.MIMETYPE_AUDIO_AAC;

    private static MediaExtractorCompat source() {
        return new MediaExtractorCompat(FragmentedMp4Extractor.newFactory(SubtitleParser.Factory.UNSUPPORTED), new FileDataSource.Factory());
    }

    private static MediaFormat open(MediaExtractorCompat source, File path, String mime) throws IOException {
        source.setDataSource(Uri.fromFile(path), 0);
        check(source.getTrackCount() == 1 && source.getDrmInitData() == null);
        MediaFormat format = source.getTrackFormat(0);
        check(mime.equals(format.getString(MediaFormat.KEY_MIME)) && format.containsKey("csd-0"));
        if (AUDIO.equals(mime)) {
            ByteBuffer asc = format.getByteBuffer("csd-0");
            check(asc != null && asc.remaining() >= 2 && ((asc.get(asc.position()) & 255) >>> 3) == 2);
        }
        source.selectTrack(0);
        return format;
    }

    static void join(File video, File audio, File output, long durationMs, BooleanSupplier cancelled) throws IOException {
        check(!output.getCanonicalFile().equals(video.getCanonicalFile())
                && !output.getCanonicalFile().equals(audio.getCanonicalFile())
                && !Files.isSymbolicLink(output.toPath()) && (!output.exists() || output.isFile() && output.length() == 0));
        boolean complete = false;
        try {
            poll(cancelled);
            check(durationMs > 0 && durationMs <= 3600000 && video.isFile() && audio.isFile()
                    && video.length() > 0 && audio.length() > 0 && video.length() <= ClearFragments.MAX_BYTES
                    && audio.length() <= ClearFragments.MAX_BYTES - video.length());
            int pictures = ClearFragments.inspect(video, true, durationMs, cancelled);
            int sound = ClearFragments.inspect(audio, false, durationMs, cancelled);
            combine(video, audio, output, durationMs, pictures, sound, cancelled);
            check(output.length() > 0 && output.length() <= ClearFragments.MAX_BYTES);
            verify(output, durationMs);
            poll(cancelled);
            complete = true;
        } catch (RuntimeException failure) {
            throw new IOException("Split-track join failed", failure);
        } finally {
            if (!complete) Files.deleteIfExists(output.toPath());
        }
    }

    private static void combine(File video, File audio, File output, long durationMs,
                                int frames, int packets, BooleanSupplier cancelled) throws IOException {
        MediaExtractorCompat v = source(), a = source();
        try {
            MediaFormat pictures = open(v, video, VIDEO);
            MediaFormat sound = open(a, audio, AUDIO);
            int rate = sound.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            int channels = sound.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            int width = pictures.getInteger(MediaFormat.KEY_WIDTH), height = pictures.getInteger(MediaFormat.KEY_HEIGHT);
            check(rate >= 8000 && rate <= 96000 && channels >= 1 && channels <= 2
                    && width > 0 && height > 0 && width <= 4096 && height <= 4096);
            MediaMuxer mux = new MediaMuxer(output.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            try {
                int[] tracks = {mux.addTrack(pictures), mux.addTrack(sound)};
                mux.start();
                ByteBuffer data = ByteBuffer.allocateDirect(ClearFragments.MAX_SAMPLE);
                MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
                int[] count = {0, 0};
                long[] last = {-1, -1};
                boolean preroll = false;
                long origin = -1;
                long[] first = {-1, -1};
                for (int attempts = 0; ; attempts++) {
                    poll(cancelled);
                    check(attempts <= frames + packets);
                    boolean hasVideo = v.getSampleTrackIndex() == 0;
                    boolean hasAudio = a.getSampleTrackIndex() == 0;
                    if (!hasVideo && !hasAudio) break;
                    int index = hasVideo && (!hasAudio || v.getSampleTime() <= a.getSampleTime()) ? 0 : 1;
                    MediaExtractorCompat current = index == 0 ? v : a;
                    long pts = current.getSampleTime();
                    int flags = current.getSampleFlags();
                    check((flags & ~MediaExtractor.SAMPLE_FLAG_SYNC) == 0);
                    if (pts < 0) {
                        // The AAC edit list may expose the one priming packet before presentation time.
                        check(index == 1 && !preroll && count[1] == 0 && Math.abs(pts + 1024000000L / rate) <= 2);
                        preroll = true;
                        current.advance();
                        continue;
                    }
                    if (origin < 0) origin = pts;
                    pts -= origin; // One shared origin preserves relative track offsets.
                    if (count[index] == 0) first[index] = pts;
                    check(pts > last[index] && pts < (durationMs + 250) * 1000
                            && (last[index] < 0 ? pts <= 250000 : pts - last[index] <= 1000000));
                    boolean key = (flags & MediaExtractor.SAMPLE_FLAG_SYNC) != 0;
                    check(index != 0 || count[index] != 0 || key);
                    long expected = current.getSampleSize();
                    check(expected > 0 && expected <= data.capacity());
                    data.clear();
                    int n = current.readSampleData(data, 0);
                    check(n == expected);
                    info.set(0, n, pts, key ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
                    mux.writeSampleData(tracks[index], data, info);
                    last[index] = pts;
                    count[index]++;
                    current.advance();
                }
                check(count[0] == frames && count[1] == packets - (preroll ? 1 : 0));
                check(count[0] >= 2 && count[1] >= 2 && Math.abs(last[0] - last[1]) <= 250000);
                check(Math.abs(first[0] - first[1]) <= 250000);
                poll(cancelled);
                mux.stop();
            } finally {
                mux.release();
            }
        } finally {
            v.release();
            a.release();
        }
    }

    private static void verify(File file, long durationMs) throws IOException {
        MediaExtractor result = new MediaExtractor();
        try {
            result.setDataSource(file.getAbsolutePath());
            check(result.getTrackCount() == 2 && result.getDrmInitData() == null);
            for (int i = 0; i < 2; i++) {
                MediaFormat format = result.getTrackFormat(i);
                check((i == 0 ? VIDEO : AUDIO).equals(format.getString(MediaFormat.KEY_MIME)));
                long duration = format.getLong(MediaFormat.KEY_DURATION);
                check(Math.abs(duration - durationMs * 1000) <= Math.min(250000, durationMs * 50 + 50000));
            }
        } finally {
            result.release();
        }
    }
}
