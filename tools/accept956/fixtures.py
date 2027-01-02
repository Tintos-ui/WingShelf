"""Self-generated colors and a tone for local decoder coverage."""
from PIL import Image
from pathlib import Path
import subprocess as sp, os
out=Path(os.environ['FRAME_ASSETS'])
out.mkdir()
imgs=[Image.new("RGB",(160,96),c) for c in ("red","lime","blue")]
for ext in ("png","jpg","webp"):imgs[0].save(out/("still."+ext))
exif=Image.Exif()
exif[274]=6
imgs[0].save(out/"portrait.jpg",exif=exif)
for ext in ("gif","webp"):
    imgs[0].save(out/("motion."+ext),save_all=True,append_images=imgs[1:],duration=[180,320,510],lossless=True,loop=0)
imgs[0].save(out/"lossy.webp",save_all=True,append_images=imgs[1:],duration=[180,320,510],lossless=False,loop=0)
def ff(*args,data=None):
    sp.run(["ffmpeg","-v","error","-nostdin",*args],input=data,check=True)
for codec,name,opts in [
    ("libvpx","vp8.webm",[]),("libvpx-vp9","vp9.webm",[]),("libaom-av1","av1.webm",["-cpu-used","8"]),
    ("libx264","avc.mp4",["-bf","0"]),("libx265","hevc.mp4",["-x265-params","pools=1:log-level=error:bframes=0"])]:
    ff("-f","rawvideo","-pix_fmt","rgb24","-s","160x96","-r","10","-i","-","-pix_fmt","yuv420p","-c:v",codec,
       "-g","10","-threads","2",*opts,out/name,data=b''.join(i.tobytes()*10 for i in imgs))
if "display_rotation" in sp.check_output(["ffmpeg","-hide_banner","-h","full"],text=True):
    ff("-display_rotation:v:0","90","-i",out/"avc.mp4","-c","copy",out/"portrait.mp4")
else:
    ff("-i",out/"avc.mp4","-c","copy","-metadata:s:v:0","rotate=90",out/"portrait.mp4")
angle=sp.check_output(["ffprobe","-v","error","-show_entries","stream_side_data=rotation","-of","csv=p=0",out/"portrait.mp4"],text=True)
assert abs(int(angle.strip().strip(",").strip()))==90,angle
ff("-f","lavfi","-i","sine=frequency=440:duration=1","-c:a","aac",out/"tone.mp4")
(out/"broken.webm").write_bytes((out/"vp9.webm").read_bytes()[:32])
