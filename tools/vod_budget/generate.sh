#!/usr/bin/env bash
# Run only in a new scratch directory.
set -euo pipefail
ffmpeg -nostdin -v error -f lavfi -i testsrc2=size=160x96:rate=12 -f lavfi -i sine=frequency=440:sample_rate=48000 \
  -t 600 -c:v libx264 -threads 2 -preset ultrafast -pix_fmt yuv420p -g 60 -bf 0 -sc_threshold 0 \
  -b:v 1900k -maxrate 1900k -minrate 1900k -bufsize 1900k -x264-params nal-hrd=cbr -c:a aac -b:a 64k source.mp4
ffmpeg -nostdin -v error -i source.mp4 -map 0 -c copy -f dash -seg_duration 5 \
  -init_seg_name 'init-$RepresentationID$.mp4' -media_seg_name 'part-$RepresentationID$-$Number$.m4s' test.mpd
ffmpeg -nostdin -v error -i source.mp4 -map 0 -c copy -f hls -hls_playlist_type vod -hls_time 5 \
  -hls_segment_filename 's%03d.ts' test.m3u8
