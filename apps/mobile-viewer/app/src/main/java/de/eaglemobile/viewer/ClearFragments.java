package de.eaglemobile.viewer;

import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.function.BooleanSupplier;

/** Strict clear single-track fMP4 subset. Bound sample allocations before the extractor sees the file. */
final class ClearFragments {
    static final long MAX_BYTES = 256L << 20;
    static final int MAX_SAMPLE = 4 << 20;
    private final boolean video;
    private int samples, fragments, id, sequence, timescale;
    private byte[] buffer = new byte[0];
    private int[] sizes;
    private long next = -1, base;
    private boolean movie, description;
    private int budget = 16384;

    private ClearFragments(boolean video) { this.video = video; }

    static void check(boolean ok) throws IOException {
        if (!ok) throw new IOException("Incomplete or unsupported clear MP4 tracks");
    }

    static void poll(BooleanSupplier cancelled) throws IOException {
        if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted())
            throw new InterruptedIOException("MP4 join cancelled");
    }

    private static String type(ByteBuffer b) {
        byte[] value = new byte[4];
        b.get(value);
        return new String(value, StandardCharsets.ISO_8859_1);
    }

    private static ByteBuffer child(ByteBuffer b, String name) throws IOException {
        int n = b.getInt();
        check(n >= 8 && n - 8 <= b.remaining() && type(b).equals(name));
        ByteBuffer content = b.slice();
        content.limit(n - 8);
        b.position(b.position() + n - 8);
        return content;
    }

    // Explicit nesting avoids arbitrary recursion, hidden auxiliary encryption boxes and multiple tracks.
    private void init(ByteBuffer b, String parent) throws IOException {
        while (b.hasRemaining()) {
            check(--budget >= 0);
            String key = type((ByteBuffer)b.duplicate().position(b.position() + 4));
            ByteBuffer x = child(b, key);
            switch (parent + "/" + key) {
                case "moov/trak": check(!movie); movie = true; init(x, key); break;
                case "moov/mvex": case "trak/mdia": case "trak/edts":
                case "mdia/minf": case "minf/stbl":
                    init(x, key); break;
                case "trak/tkhd":
                    check(id == 0);
                    id = x.getInt(x.get(0) == 1 ? 20 : 12);
                    check(id > 0);
                    break;
                case "mdia/mdhd":
                    check(timescale == 0);
                    timescale = x.getInt(x.get(0) == 1 ? 20 : 12);
                    check(timescale > 0 && timescale <= 10_000_000);
                    break;
                case "stbl/stsd":
                    check(!description && x.getInt() == 0 && x.getInt() == 1);
                    description = true;
                    ByteBuffer entry = child(x, video ? "avc1" : "mp4a");
                    check(!x.hasRemaining());
                    entry.position(video ? 78 : 28);
                    ByteBuffer config = child(entry, video ? "avcC" : "esds");
                    check(config.remaining() >= 7 && (!video || (config.get(4) & 3) == 3));
                    init(entry, "config");
                    break;
                case "edts/elst":
                    check(x.getInt() == 0 && x.getInt() == 1 && x.getInt() == 0
                            && x.getInt() >= 0 && x.getInt() == 65536 && !x.hasRemaining());
                    break;
                case "stbl/stsz": check(x.getInt(4) == 0 && x.getInt(8) == 0); break;
                case "stbl/stts": case "stbl/stco": case "stbl/stsc": check(x.getInt(4) == 0); break;
                case "moov/mvhd": case "moov/udta": case "mvex/trex": case "mdia/hdlr":
                case "minf/dinf": case "minf/vmhd": case "minf/smhd":
                case "config/pasp": case "config/btrt": case "config/colr": break;
                default: throw new IOException("Unsupported MP4 init box");
            }
        }
    }

    private long fragment(ByteBuffer b) throws IOException {
        int header = b.remaining() + 16; // moof plus mdat header
        ByteBuffer mfhd = child(b, "mfhd");
        int seq = mfhd.getInt(4);
        check(seq >= 0 && (fragments == 0 || seq == sequence + 1) && ++fragments <= 1024);
        sequence = seq;
        ByteBuffer traf = child(b, "traf");
        check(!b.hasRemaining());
        ByteBuffer tfhd = child(traf, "tfhd");
        int flags = tfhd.getInt();
        check((flags & ~0x38) == 0x20000 && tfhd.getInt() == id);
        int duration = (flags & 8) != 0 ? tfhd.getInt() : 0;
        int size = (flags & 16) != 0 ? tfhd.getInt() : 0;
        if ((flags & 32) != 0) tfhd.getInt();
        check(!tfhd.hasRemaining());
        ByteBuffer tfdt = child(traf, "tfdt");
        int version = tfdt.getInt();
        check(version == 0 || version == 0x1000000);
        long start = version == 0 ? Integer.toUnsignedLong(tfdt.getInt()) : tfdt.getLong();
        check(start >= 0 && start < Long.MAX_VALUE / 1_000_000 && !tfdt.hasRemaining());
        if (next == -1) base = next = start;
        check(start == next);
        ByteBuffer run = child(traf, "trun");
        check(!traf.hasRemaining());
        int options = run.getInt(), count = run.getInt();
        // Explicit data offset, no composition offsets or reordered frames.
        check((options & ~0x704) == 1 && count > 0 && count <= 65536 && run.getInt() == header);
        if ((options & 4) != 0) run.getInt();
        if (video) sizes = new int[count];
        samples += count;
        check(samples <= 500000);
        long bytes = 0;
        for (int i = 0; i < count; i++) {
            if ((options & 256) != 0) duration = run.getInt();
            if ((options & 512) != 0) size = run.getInt();
            if ((options & 1024) != 0) run.getInt();
            check(duration > 0 && duration <= timescale && size > 0 && size <= MAX_SAMPLE);
            if (video) sizes[i] = size;
            next += duration;
            bytes += size;
        }
        check(!run.hasRemaining());
        return bytes;
    }

    // Media3 converts length-prefixed AVC to Annex B. Reject lengths that would
    // consume another sample before allocating or handing bytes to the extractor.
    private void checkVideo(RandomAccessFile file, BooleanSupplier cancel) throws IOException {
        byte[] data = buffer;
        for (int size : sizes) {
            poll(cancel);
            if (size > data.length) buffer = data = new byte[Math.min(MAX_SAMPLE, size * 2)];
            file.readFully(data, 0, size);
            ByteBuffer sample = ByteBuffer.wrap(data, 0, size);
            int units = 0;
            while (sample.hasRemaining()) {
                int n = sample.getInt();
                check(n > 0 && n <= sample.remaining() && ++units <= 1024);
                sample.position(sample.position() + n);
            }
        }
    }

    static int inspect(File path, boolean video, long durationMs, BooleanSupplier cancel) throws IOException {
        ClearFragments track = new ClearFragments(video);
        try (RandomAccessFile file = new RandomAccessFile(path, "r")) {
            long pending = 0;
            while (file.getFilePointer() < file.length()) {
                poll(cancel);
                check(--track.budget >= 0);
                int size = file.readInt();
                String key = type(ByteBuffer.allocate(4).putInt(0, file.readInt()));
                check(size >= 8 && size - 8 <= file.length() - file.getFilePointer());
                if (pending > 0) {
                    check(key.equals("mdat") && size - 8 == pending);
                    if (video) track.checkVideo(file, cancel);
                    else file.seek(file.getFilePointer() + pending);
                    pending = 0;
                    continue;
                }
                check(size <= 512 * 1024);
                if (key.equals("ftyp") || key.equals("styp") || key.equals("sidx")) {
                    file.seek(file.getFilePointer() + size - 8);
                    continue;
                }
                byte[] payload = new byte[size - 8];
                file.readFully(payload);
                if (!track.movie) {
                    check(key.equals("moov"));
                    track.init(ByteBuffer.wrap(payload), key);
                    check(track.movie && track.description && track.id > 0 && track.timescale > 0);
                } else {
                    check(key.equals("moof"));
                    pending = track.fragment(ByteBuffer.wrap(payload));
                }
            }
            check(pending == 0 && track.fragments > 0);
            long ms = (track.next - track.base) * 1000 / track.timescale;
            check(Math.abs(ms - durationMs) <= Math.min(250, durationMs / 20 + 50));
            return track.samples;
        } catch (RuntimeException malformed) {
            throw new IOException("Invalid fragment layout", malformed);
        }
    }
}
