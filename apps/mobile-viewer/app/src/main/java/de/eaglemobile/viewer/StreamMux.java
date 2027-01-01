package de.eaglemobile.viewer;

import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.function.BooleanSupplier;

/** One continuous, clear AVC transport stream, optionally with AAC-LC audio.
 * Caller owns fresh scratch files and checks duration against the finite playlist.
 * TS has no obligatory end marker, so framing alone cannot detect a missing segment. */
final class StreamMux {
    private static final int PACKET = 188;
    private static final long LIMIT = 256L * 1024 * 1024;
    private static final long MAX_US = 6L * 3600 * 1_000_000;

    static void convert(File input, File output, BooleanSupplier cancelled) throws IOException {
        if (!input.isFile() || input.getCanonicalFile().equals(output.getCanonicalFile())
                || (output.exists() && (!output.isFile() || output.length() != 0)))
            throw new IOException("Expected separate scratch files");
        boolean done = false;
        try {
            Timing timing = new Timing();
            boolean audio = inspect(input, cancelled, timing);
            check(cancelled);
            copy(input, output, audio, timing, cancelled);
            check(cancelled);
            require(output.length() > 0 && output.length() <= LIMIT);
            MediaExtractor verify = new MediaExtractor();
            try {
                verify.setDataSource(output.getAbsolutePath());
                require(verify.getTrackCount() == (audio ? 2 : 1));
                for (int i = 0; i < verify.getTrackCount(); i++) {
                    MediaFormat format = verify.getTrackFormat(i);
                    require(format.getLong(MediaFormat.KEY_DURATION) > 0);
                    require((i == 0 ? MediaFormat.MIMETYPE_VIDEO_AVC : MediaFormat.MIMETYPE_AUDIO_AAC)
                            .equals(format.getString(MediaFormat.KEY_MIME)));
                }
            } finally {
                verify.release();
            }
            check(cancelled);
            done = true;
        } catch (RuntimeException error) {
            throw new IOException("Failed to remux transport stream", error);
        } finally {
            if (!done && output.exists() && !output.delete()) throw new IOException("Cannot remove partial MP4");
        }
    }

    private static void require(boolean valid) throws IOException {
        if (!valid) throw new IOException("Incomplete or unsupported transport stream");
    }

    private static void check(BooleanSupplier cancelled) throws IOException {
        if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted())
            throw new InterruptedIOException("Conversion cancelled");
    }

    private static int word(byte[] b, int offset) {
        return ((b[offset] & 255) << 8) | (b[offset + 1] & 255);
    }

    // Extractors can clamp timestamps earlier than the first PES to zero.
    // Read each track's initial PTS before normalizing, including 33-bit wrap.
    private static final class Timing {
        long video = -1, audio = -1;

        void read(byte[] b, int p, boolean picture) throws IOException {
            if ((picture ? video : audio) != -1) return;
            require(p + 14 <= PACKET && (b[p + 7] & 128) != 0 && (b[p + 8] & 255) >= 5);
            int a = p + 9;
            require((b[a] & b[a + 2] & b[a + 4] & 1) != 0);
            long ticks = ((long) (b[a] & 14) << 29) | ((long) (word(b, a + 1) >> 1) << 15)
                    | (word(b, a + 3) >> 1);
            if (picture) video = ticks;
            else audio = ticks;
        }

        long offsetUs() throws IOException {
            if (audio < 0) return 0;
            long half = 1L << 32;
            long difference = ((video - audio + half) & (2 * half - 1)) - half;
            require(Math.abs(difference) <= 2 * 90000);
            return difference * 1_000_000 / 90000;
        }
    }

    // Check the program map independently: an extractor may silently omit unsupported
    // tracks or stop at the first broken packet. Accept only single-packet PAT/PMT.
    private static boolean inspect(File input, BooleanSupplier cancelled, Timing timing) throws IOException {
        long length = input.length();
        require(length > 0 && length <= LIMIT && length % PACKET == 0);
        int map = -1, video = -1, audio = -1;
        int[] counters = new int[8192];
        Arrays.fill(counters, -1);
        int[] remaining = new int[8192];
        byte[] packet = new byte[PACKET];
        try (DataInputStream stream = new DataInputStream(new BufferedInputStream(new FileInputStream(input)))) {
            for (long offset = 0; offset < length; offset += PACKET) {
                if (offset % (512 * PACKET) == 0) check(cancelled);
                stream.readFully(packet);
                int pid = word(packet, 1) & 8191;
                int control = packet[3] & 255;
                require(packet[0] == 0x47 && (packet[1] & 128) == 0 && control < 64 && control >= 16);
                if (pid == 8191 || (control & 16) == 0) continue;
                int p = (control & 32) == 0 ? 4 : 5 + (packet[4] & 255);
                require(p < PACKET);
                boolean start = (packet[1] & 64) != 0;
                if (pid == 0 || pid == map) {
                    require(start);
                    p += 1 + (packet[p] & 255);
                    require(p + 12 <= PACKET && packet[p] == (pid == 0 ? 0 : 2));
                    int end = p + 3 + (word(packet, p + 1) & 4095) - 4; // Exclude CRC.
                    require(end + 4 <= PACKET && packet[p + 6] == 0 && packet[p + 7] == 0);
                    if (pid == 0) {
                        require(end == p + 12 && word(packet, p + 8) != 0);
                        int next = word(packet, p + 10) & 8191;
                        require(next > 0 && next < 8191 && (map == -1 || map == next));
                        map = next;
                    } else {
                        int v = -1, a = -1;
                        p += 12 + (word(packet, p + 10) & 4095);
                        while (p < end) {
                            require(p + 5 <= end);
                            int id = word(packet, p + 1) & 8191;
                            require(id > 0 && id < 8191 && id != map);
                            if (packet[p] == 0x1b && v == -1) v = id;
                            else if (packet[p] == 0x0f && a == -1) a = id;
                            else throw new IOException("Unsupported stream tracks");
                            p += 5 + (word(packet, p + 3) & 4095);
                        }
                        require(p == end && v != -1 && v != a && (video == -1 || (video == v && audio == a)));
                        video = v;
                        audio = a;
                    }
                } else if (pid == video || pid == audio) {
                    int count = control & 15;
                    require(counters[pid] < 0 ? start : count == ((counters[pid] + 1) & 15));
                    counters[pid] = count;
                    if (start) {
                        require(remaining[pid] <= 0 && p + 9 <= PACKET && word(packet, p) == 0
                                && packet[p + 2] == 1 && (packet[p + 6] & 48) == 0);
                        timing.read(packet, p, pid == video);
                        int size = word(packet, p + 4);
                        remaining[pid] = size == 0 ? -1 : size + 6;
                    }
                    if (remaining[pid] >= 0) {
                        remaining[pid] -= PACKET - p;
                        require(remaining[pid] >= 0);
                    }
                }
            }
        }
        require(video >= 0 && counters[video] >= 0 && remaining[video] <= 0);
        if (audio >= 0) require(counters[audio] >= 0 && remaining[audio] <= 0);
        return audio >= 0;
    }

    private static void copy(File input, File output, boolean audio, Timing timing, BooleanSupplier cancelled) throws IOException {
        MediaExtractor source = new MediaExtractor();
        MediaMuxer mux = null;
        try {
            source.setDataSource(input.getAbsolutePath());
            require(source.getTrackCount() == (audio ? 2 : 1));
            int video = -1, sound = -1;
            for (int i = 0; i < source.getTrackCount(); i++) {
                String type = source.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
                if (MediaFormat.MIMETYPE_VIDEO_AVC.equals(type)) video = i;
                if (MediaFormat.MIMETYPE_AUDIO_AAC.equals(type)) sound = i;
                source.selectTrack(i);
            }
            require(video >= 0 && audio == (sound >= 0));
            mux = new MediaMuxer(output.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int picture = mux.addTrack(source.getTrackFormat(video));
            MediaFormat aac = audio ? source.getTrackFormat(sound) : null;
            int rate = audio ? aac.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 0;
            if (audio) require(rate > 0 && rate <= 96000);
            int music = audio ? mux.addTrack(aac) : -1;
            mux.start();
            ByteBuffer bytes = ByteBuffer.allocateDirect(8 * 1024 * 1024);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            long skew = timing.offsetUs();
            long firstVideo = -1, firstAudio = -1;
            long total = 0;
            long lastVideo = -1, lastAudio = -1;
            int samples = 0;
            while (source.getSampleTrackIndex() >= 0) {
                check(cancelled);
                long pts = source.getSampleTime();
                int flags = source.getSampleFlags();
                require(pts >= 0 && pts <= MAX_US && ++samples <= 1_000_000
                        && (flags & (MediaExtractor.SAMPLE_FLAG_ENCRYPTED | MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME)) == 0);
                bytes.clear();
                int size = source.readSampleData(bytes, 0);
                total += size;
                require(size > 0 && size <= bytes.capacity() && total <= LIMIT);
                if (source.getSampleTrackIndex() == video) {
                    if (firstVideo < 0) firstVideo = pts;
                    pts = pts - firstVideo + Math.max(0, skew);
                    boolean sync = (flags & MediaExtractor.SAMPLE_FLAG_SYNC) != 0;
                    require(lastVideo < 0 ? sync : pts >= lastVideo - 1_000_000);
                    info.set(0, size, pts, sync ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
                    mux.writeSampleData(picture, bytes, info);
                    lastVideo = Math.max(pts, lastVideo);
                } else {
                    require(audio);
                    if (firstAudio < 0) firstAudio = pts;
                    pts = pts - firstAudio + Math.max(0, -skew);
                    if (lastAudio >= 0) {
                        // Restore AAC-LC cadence for the clipped start only.
                        long next = lastAudio + 1_024_000_000L / rate;
                        if (pts < next && next - pts <= Math.max(0, skew) + 50) pts = next;
                        require(pts > lastAudio);
                    }
                    // Extractors may expose one or several ADTS frames per sample.
                    // MP4 carries raw access units and a separate AudioSpecificConfig.
                    boolean framed = adts(bytes, 0, size);
                    int position = 0, frame = 0;
                    while (position < size) {
                        check(cancelled);
                        int header = 0, length = size;
                        if (framed) {
                            require(adts(bytes, position, size));
                            header = (bytes.get(position + 1) & 1) != 0 ? 7 : 9;
                            length = ((bytes.get(position + 3) & 3) << 11)
                                    | ((bytes.get(position + 4) & 255) << 3)
                                    | ((bytes.get(position + 5) & 224) >> 5);
                            require(length > header && position + length <= size && (bytes.get(position + 6) & 3) == 0);
                        }
                        lastAudio = pts + frame++ * 1_024_000_000L / rate;
                        info.set(position + header, length - header, lastAudio, MediaCodec.BUFFER_FLAG_KEY_FRAME);
                        mux.writeSampleData(music, bytes, info);
                        position += length;
                    }
                }
                if (!source.advance()) break;
            }
            require(lastVideo > 0 && (!audio || (lastAudio > 0 && Math.abs(lastVideo - lastAudio) < 2_000_000)));
            check(cancelled);
            mux.stop();
        } finally {
            source.release();
            if (mux != null) mux.release();
        }
    }

    private static boolean adts(ByteBuffer data, int at, int size) {
        return at + 7 <= size && (data.get(at) & 255) == 255 && (data.get(at + 1) & 246) == 240;
    }
}
