"""Mobile-only YouTube downloads. Store the video identity, not signed URLs."""
import json
import os
import re
import threading
import time
from urllib.parse import parse_qs, urlsplit

VIDEO_ID = re.compile(r'[A-Za-z0-9_-]{11}\Z')
HOSTS = {'youtube.com', 'www.youtube.com', 'm.youtube.com', 'youtu.be'}
_runtime = ''
_previews = {}
_preview_lock = threading.Lock()
_PREVIEW_TTL = 90


def configure(runtime):
    global _runtime
    _runtime = runtime


def video_id(link):
    try:
        parsed = urlsplit(link.strip())
        if (parsed.scheme != 'https' or parsed.hostname not in HOSTS
                or parsed.username or parsed.password or parsed.port not in (None, 443)):
            raise ValueError()
        parts = parsed.path.strip('/').split('/')
        if parsed.hostname == 'youtu.be' and len(parts) == 1:
            result = parts[0]
        elif parsed.path == '/watch':
            result = parse_qs(parsed.query).get('v', [''])[0]
        elif len(parts) == 2 and parts[0] in ('shorts', 'live'):
            result = parts[1]
        else:
            result = ''
        if VIDEO_ID.fullmatch(result):
            return result
    except ValueError:
        pass
    raise ValueError('Inserisci il link HTTPS di un singolo video YouTube.')


def watch_url(identity):
    return 'https://www.youtube.com/watch?v=' + identity


def _formats(rows):
    """Pick directly downloadable AVC/AAC MP4 renditions, one per height."""
    tracks = []
    for row in rows:
        if row.get('has_drm') or row.get('protocol') != 'https':
            continue
        url = urlsplit(row.get('url') or '')
        host = url.hostname or ''
        if url.scheme != 'https' or not host.endswith('.googlevideo.com'):
            continue
        tracks.append(row)
    audio = max((x for x in tracks if x.get('ext') == 'm4a' and
                 x.get('vcodec') == 'none' and (x.get('acodec') or '').startswith('mp4a') and
                 not x.get('is_drc')), key=lambda x: (x.get('language_preference') or 0, x.get('abr') or 0), default=None)
    choices = {}
    for row in tracks:
        label = re.match(r'^(\d{2,4})p(?:\d+)?(?:\s|$)', row.get('format_note') or '')
        height = int(label[1]) if label else (row.get('height') or 0)
        if not height or row.get('ext') != 'mp4' or not (row.get('vcodec') or '').startswith('avc1'):
            continue
        combined = (row.get('acodec') or '').startswith('mp4a')
        separate = audio if row.get('acodec') == 'none' else None
        if not combined and not separate:
            continue
        score = (combined, row.get('tbr') or 0)
        if height not in choices or score > choices[height][0]:
            choices[height] = (score, row, separate)
    return {height: (video, audio) for height, (_, video, audio) in choices.items()}


class _Quiet:
    def debug(self, message): pass
    def warning(self, message): pass
    def error(self, message): pass


def _inspect(identity):
    import yt_dlp
    settings = {'quiet': True, 'logger': _Quiet(), 'noplaylist': True,
                'socket_timeout': 12, 'extractor_retries': 1, 'cachedir': False}
    if _runtime and os.path.isfile(_runtime):
        settings['js_runtimes'] = {'quickjs': {'path': _runtime}}
    with yt_dlp.YoutubeDL(settings) as engine:
        try:
            result = engine.extract_info(watch_url(identity), download=False)
        except yt_dlp.utils.DownloadError:
            raise ValueError('YouTube non ha reso disponibile questo video per il download.') from None
    if result.get('is_live') or result.get('live_status') in ('is_live', 'is_upcoming', 'post_live'):
        raise ValueError('Le dirette e le première non sono scaricabili.')
    options = _formats(result.get('formats') or [])
    if not options:
        raise ValueError('Nessuna qualità MP4 con audio disponibile per questo video.')
    return result, options


def preview_json(link):
    identity = video_id(link)
    result, options = _inspect(identity)
    with _preview_lock:
        _previews.pop(identity, None)
        if len(_previews) >= 8:
            _previews.pop(next(iter(_previews)))
        _previews[identity] = (time.monotonic(), options)
    return json.dumps({'id': identity, 'title': (result.get('title') or 'Video YouTube')[:240],
                       'heights': sorted(options, reverse=True)}, ensure_ascii=False)


def resolve(link, height, fresh=False):
    identity = video_id(link)
    options = None
    with _preview_lock:
        preview = _previews.get(identity)
        if not fresh and preview and time.monotonic() - preview[0] < _PREVIEW_TTL:
            options = preview[1]
    if options is None:
        _, options = _inspect(identity)
    if height not in options:
        raise ValueError('La qualità scelta non è più disponibile.')
    video, audio = options[height]
    def track(row):
        return {'format_id': str(row.get('format_id') or ''), 'url': row['url'],
                'headers': row.get('http_headers') or {}, 'size': row.get('filesize') or 0}
    return {'height': height, **track(video), 'audio': track(audio) if audio else None}
