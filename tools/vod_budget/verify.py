"""Independent FFmpeg oracle. Only generated files in the scratch directory."""
import json,subprocess,sys
from pathlib import Path
root=Path(sys.argv[1])
def run(*args):
    return subprocess.check_output(args,timeout=120).decode().strip()
def probe(name):
    p=root/(name+'.mp4')
    common=['-v','error','-protocol_whitelist','file']
    streams=json.loads(run('ffprobe',*common,'-show_streams','-of','json',str(p)))['streams']
    assert [s['codec_name'] for s in streams]==['h264','aac']
    assert [int(s['nb_frames']) for s in streams]==[7200,28126]
    start=[float(s['start_time']) for s in streams]
    end=[start[i]+float(s['duration']) for i,s in enumerate(streams)]
    assert max(start)-min(start)<0.025 and max(end)-min(end)<0.025
    assert all(abs(t-600)<0.03 for t in end)
    # Decode video and hash all visible pixels, independently decode all AAC.
    args=['ffmpeg','-nostdin','-xerror',*common,'-i',str(p)]
    pixels=run(*args,'-map','0:v','-pix_fmt','yuv420p','-fps_mode','passthrough','-f','hash','-')
    run(*args,'-map','0:a','-f','null','-')
    # All AAC payloads in order, independent of the container start/edit list.
    audio=run(*args,'-map','0:a','-c','copy','-f','hash','-')
    print(name,'start',start,'end',end,'video',pixels,'audio',audio,flush=True)
    return pixels,audio
ref=probe('source')
for mode in ['hls','dash','split']:
    assert probe(mode)==ref
