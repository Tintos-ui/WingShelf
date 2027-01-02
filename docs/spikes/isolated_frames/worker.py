"""Disposable Linux decoder. Only invoked by broker with allowlisted synthetic assets."""
import copy  # GIF palette copying is lazy; preload before the syscall filter.
import ctypes
import errno
from hashlib import sha256
from io import BytesIO
import os
import resource
import socket
import struct
import sys

from PIL import Image, GifImagePlugin, JpegImagePlugin, PngImagePlugin, WebPImagePlugin


def require(ok):
    if not ok:
        os._exit(2)


def isolate():
    # Finish loading decoder modules before accepting input. No plugins or paths from the peer.
    Image.preinit()
    Image.MAX_IMAGE_PIXELS = 320 * 240
    resource.setrlimit(resource.RLIMIT_AS, (256 << 20, 256 << 20))
    resource.setrlimit(resource.RLIMIT_CPU, (2, 2))
    resource.setrlimit(resource.RLIMIT_CORE, (0, 0))
    lib = ctypes.CDLL("libseccomp.so.2")
    lib.seccomp_init.restype = ctypes.c_void_p
    ctx = ctypes.c_void_p(lib.seccomp_init(0x50000 | errno.EPERM))
    require(ctx.value)
    for name in b"read write exit exit_group rt_sigreturn brk mmap munmap mremap futex".split():
        number = lib.seccomp_syscall_resolve_name(name)
        require(number >= 0 and lib.seccomp_rule_add(ctx, 0x7fff0000, number, 0) == 0)
    require(lib.seccomp_load(ctx) == 0)
    for family in (socket.AF_INET, socket.AF_INET6, socket.AF_UNIX):
        try:
            socket.socket(family).close()
        except PermissionError:
            continue
        os._exit(2)
    try:
        os.open(os.devnull, os.O_RDONLY)
    except PermissionError:
        return
    os._exit(2)


def decode(data):
    with Image.open(BytesIO(data), formats=("JPEG", "PNG", "WEBP", "GIF")) as image:
        n = getattr(image, "n_frames", 1)
        require(1 <= n <= 8 and 0 < image.width <= 320 and 0 < image.height <= 240)
        frames = bytearray()
        elapsed = 0
        for index in range(n):
            image.seek(index)
            image.load()
            require(image.info.get("timestamp", elapsed) == elapsed)
            # One full composited frame at a time. No filename or textual metadata in the receipt.
            with image.convert("RGB") as frame:
                digest = sha256(frame.tobytes()).digest()
                frames.extend(struct.pack(">IHH32s", elapsed, *frame.size, digest))
            if n > 1:
                delay = image.info["duration"]
                require(type(delay) is int and 0 < delay <= 60000)
                elapsed += delay
        return sha256(data).digest() + frames


if __name__ == "__main__":
    isolate()
    os.write(1, b"R")
    body = sys.stdin.buffer.read(65537)
    require(0 < len(body) <= 65536)
    result = decode(body)
    require(os.write(1, result) == len(result))
    os._exit(0)
