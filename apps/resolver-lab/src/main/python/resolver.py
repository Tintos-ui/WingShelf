"""Metadata only: verified local replay, no URL downloader or user options."""
import hashlib
import json
import re
import time
from xml.etree import ElementTree
from urllib.parse import urlsplit

BASE = 'https://raw.githubusercontent.com/Tintos-ui/WingShelf/f3dc65e271e52745fdeb5b641cd9732637590c7e/vod/'
PINS = {
    BASE+'count.m3u8': '99cf8c7aee4e12d8f7221dd5882d505b809d33c13de377b44abca56374fe7562',
    BASE+'count.mpd': 'ab1d62eef7ecebd8651fa416caf5971022df5780cc9b9143d3d26b2b5bbbecca',
}


class Offline:
    # Only parser configuration and formatting, intentionally no transport.
    params = {}

    class Styles:
        EMPHASIS = ''

    def _format_err(self, name, *args, **kwargs):
        return name


def require(ok):
    if not ok:
        raise ValueError('Unsupported manifest or track')


def resolve(url, body, selected, token, budget_ms):
    require(selected is True and type(url) is str and len(url) <= 256 and url in PINS)
    u = urlsplit(url)
    require(u.scheme == 'https' and u.netloc == 'raw.githubusercontent.com'
            and not u.query and not u.fragment)
    require(type(body) is str and 0 < len(body) <= 65536 and body.isascii())
    require(type(budget_ms) is int and 0 < budget_ms <= 15000)
    end = time.monotonic() + budget_ms / 1000

    def poll():
        if token.isCancelled() or time.monotonic() >= end:
            raise InterruptedError('Cancelled or expired')

    poll()
    fingerprint = hashlib.sha256(body.encode()).hexdigest()
    require(fingerprint == PINS[url])
    from yt_dlp.version import __version__
    from yt_dlp.extractor.common import InfoExtractor
    require(__version__ == '2026.12.12')
    parser = InfoExtractor(Offline())
    poll()
    if url.endswith('.mpd'):
        require(not re.search(r'<!|&|ContentProtection|pssh|xlink:href|xml:base|default_KID', body, re.I))
        root = ElementTree.fromstring(body)
        require(root.get('type') == 'static' and root.get('mediaPresentationDuration') == 'PT8.0S')
        # yt-dlp's URL extractor may consume exactly the reviewed response once.
        # No urllib handler, downloader, plugin, headers, query or redirects.
        from types import SimpleNamespace

        class RestrictedMPD(InfoExtractor):
            consumed = False

            def _download_xml_handle(self, address, video_id, **options):
                poll()
                require(not self.consumed and address == url and video_id == 'count')
                require(not any(options.get(k) for k in ('headers', 'query', 'data')))
                self.consumed = True
                return root, SimpleNamespace(url=url)

        adapter = RestrictedMPD(Offline())
        formats, subtitles = adapter._extract_mpd_formats_and_subtitles(url, 'count')
        require(adapter.consumed)
        require(not subtitles and len(formats) == 2)
        tracks = []
        for i, f in enumerate(formats):
            poll()
            require(f['protocol'] == 'http_dash_segments' and not f.get('has_drm')
                    and f['url'] == f['manifest_url'] == url and f['fragment_base_url'] == BASE
                    and f['format_id'] == str(i))
            parts = f['fragments']
            require(len(parts) == 3 and [p['path'] for p in parts] ==
                    [f'init-{i}.m4s', f'p-{i}-1.m4s', f'p-{i}-2.m4s'])
            require(all('url' not in p for p in parts))
            require(abs(sum(p['duration'] for p in parts[1:])-8) < 0.05)
            if i == 0:
                require((f['vcodec'], f['acodec'], f['width'], f['height']) ==
                        ('avc1.42c00b', 'none', 320, 180))
                tracks.append(dict(id='0', codec=f['vcodec'], width=f['width'], height=f['height']))
            else:
                require(f['vcodec'] == 'none' and f['acodec'] == 'mp4a.40.2' and f['asr'] == 48000)
                tracks.append(dict(id='1', codec=f['acodec'], sampleRate=f['asr']))
        choice = dict(id='dash-0+1', protocol='dash', audio='required', tracks=tracks)
    else:
        lines = body.splitlines()
        require(lines[0] == '#EXTM3U' and lines[-1] == '#EXT-X-ENDLIST'
                and '#EXT-X-PLAYLIST-TYPE:VOD' in lines and '#EXT-X-KEY' not in body
                and [s for s in lines if not s.startswith('#')] == ['h0.ts', 'h1.ts'])
        require(sum(float(s[8:-1]) for s in lines if s.startswith('#EXTINF:')) == 8)
        formats, subtitles = parser._parse_m3u8_formats_and_subtitles(body, url, 'mp4')
        require(not subtitles and len(formats) == 1 and formats[0]['protocol'] == 'm3u8_native'
                and formats[0]['url'] == url and formats[0].get('has_drm') is False)
        # No CODECS in the media playlist. Never infer audio from the file name.
        choice = dict(id='hls-0', protocol='hls', audio='unknown', tracks=[])
    poll()
    return json.dumps(dict(schema=1, engine=__version__, sha256=fingerprint, durationMs=8000,
                           choices=[choice]), separators=(',', ':'), allow_nan=False)
