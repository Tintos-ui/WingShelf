ffmpeg -v error -nostdin -f lavfi -i testsrc2=size=160x96:rate=10 -f lavfi -i sine=frequency=440:sample_rate=48000 \
  -t 300 -c:v libx264 -threads 2 -preset ultrafast -g 16 -bf 0 -sc_threshold 0 -b:v 4000k -maxrate 4000k \
  -minrate 4000k -bufsize 4000k -x264-params nal-hrd=cbr -c:a aac -b:a 64k "$RUNNER_TEMP/trimassets/source.mp4"
