"""No network. Extract one MP4 choice from a reviewed MDN example."""
from html import unescape
from html.parser import HTMLParser
import re
from urllib.parse import urljoin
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




ORIGIN = 'https://interactive-examples.mdn.mozilla.net'
VIDEO = re.compile(r'/media/cc0-videos/[A-Za-z0-9_-]{1,100}\.(mp4|webm)')


class Example(HTMLParser):
    def __init__(self):
        super().__init__()
        self.open = False
        self.count = 0
        self.urls = []

    def handle_starttag(self, tag, attrs):
        require(tag in ('video', 'source', 'a'))
        data = dict(attrs)
        require(len(data) == len(attrs))
        if tag == 'video':
            self.count += 1
            require(self.count == 1 and set(data) <= {'controls', 'width', 'height'})
            self.open = True
        elif tag == 'source':
            require(self.open and set(data) == {'src', 'type'})
            path = data['src']
            match = VIDEO.fullmatch(path or '')
            require(match and data['type'] == 'video/' + match[1] and len(self.urls) < 4)
            self.urls.append(path)
        else:
            require(self.open and set(data) == {'href'} and data['href'] in self.urls)

    def handle_endtag(self, tag):
        require(tag in ('video', 'source', 'a') and self.open)
        if tag == 'video':
            self.open = False


def resolve_page(url, html):
    require(type(url) is str and url.startswith(ORIGIN)
            and re.fullmatch(r'/pages/tabbed/[A-Za-z0-9_-]{1,80}\.html', url[len(ORIGIN):]))
    require(type(html) is str and len(html.encode()) <= 65536 and html.count('id="html-editor"') == 1)
    block = html.split('id="html-editor"', 1)[1].split('</div>', 1)[0]
    require(block.count('<pre><code>') == block.count('</code></pre>') == 1)
    example = block.split('<pre><code>', 1)[1].split('</code></pre>', 1)[0]
    require(len(example) <= 4096 and '<' not in example)
    parser = Example()
    parser.feed(unescape(example))
    parser.close()
    require(parser.count == 1 and not parser.open)
    paths = [p for p in parser.urls if p.endswith('.mp4')]
    require(len(paths) == 1 and len({p.rsplit('.', 1)[0] for p in parser.urls}) == 1)
    # Only validated, same-origin MP4/WebM paths reach the format parser.
    from yt_dlp.extractor.common import InfoExtractor
    from yt_dlp.version import __version__
    require(__version__ == '2026.12.12')
    safe = '<video>' + ''.join(f'<source src="{p}" type="video/{p.split(".")[-1]}">' for p in parser.urls) + '</video>'
    entries = InfoExtractor(Offline())._parse_html5_media_entries(url, safe, 'public-demo')
    require(len(entries) == 1)
    choices = [f['url'] for f in entries[0]['formats'] if f.get('ext') == 'mp4']
    require(choices == [urljoin(url, paths[0])])
    return choices[0]
