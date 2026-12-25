"""Per-title native Kodi audio and subtitle preferences, shared with downloads."""
import json
import os
import re
import tempfile
import threading
import unicodedata

from platformcode import subtitlepolicy

_lock = threading.RLock()
_owner = None
_language_alias = {'ita': 'it', 'italian': 'it', 'italiano': 'it', 'eng': 'en',
                   'english': 'en', 'inglese': 'en', 'fre': 'fr', 'fra': 'fr',
                   'deu': 'de', 'ger': 'de', 'spa': 'es', 'jpn': 'ja'}
_properties = ['currentaudiostream', 'audiostreams', 'subtitleenabled',
               'currentsubtitle', 'subtitles']


def _text(value):
    value = re.sub(r'\[/?[A-Za-z][^\]]*\]', '', str(value or ''))
    return ' '.join(re.findall(r'[^\W_]+', unicodedata.normalize('NFKC', value).casefold()))


def identity(item):
    """Canonical catalogue identity plus a title alias for legacy downloads."""
    if item is None or getattr(item, 'is_live_channel', False):
        return '', ''
    kind = getattr(item, 'contentType', '')
    info = getattr(item, 'infoLabels', None) or {}
    if kind in ('episode', 'tvshow', 'season'):
        title = (getattr(item, 'contentSerieName', '') or info.get('tvshowtitle') or
                 getattr(item, 'show', '') or (getattr(item, 'fulltitle', '') if kind == 'tvshow' else ''))
        url = getattr(item, '_cw_show_url', '') or getattr(item, 'url', '')
        match = re.search(r'/(?:titles|iframe)/(\d+)(?:[-/?#]|$)', url)
        if match and getattr(item, 'channel', '') == 'streamingcommunity':
            primary = 'series:sc:' + match.group(1)
        else:
            tmdb = info.get('series_tmdb_id') or info.get('tvshow_tmdb_id')
            if not tmdb and kind == 'tvshow':
                tmdb = info.get('tmdb_id')
            primary = 'series:tmdb:' + str(tmdb) if tmdb else ''
        return primary, 'series:title:' + _text(title) if _text(title) else ''
    if kind in ('movie', 'film'):
        title = getattr(item, 'fulltitle', '') or info.get('title') or getattr(item, 'title', '')
        tmdb = info.get('tmdb_id')
        return ('movie:tmdb:' + str(tmdb) if tmdb else '',
                'movie:title:' + _text(title) if _text(title) else '')
    return '', ''


def download_identity(entry):
    if not entry:
        return '', ''
    saved = entry.get('track_identity')
    if isinstance(saved, (list, tuple)) and len(saved) == 2 and all(isinstance(s, str) for s in saved):
        return tuple(saved)
    series = entry.get('type') == 'episode'
    title = _text(entry.get('show_title' if series else 'title'))
    return '', (('series' if series else 'movie') + ':title:' + title if title else '')


class Store:
    def __init__(self, path):
        self.path = path

    def _read(self):
        try:
            with open(self.path, encoding='utf-8') as file:
                data = json.load(file)
            if isinstance(data.get('choices'), dict) and isinstance(data.get('aliases'), dict):
                return data
        except (OSError, ValueError, AttributeError):
            pass
        return {'choices': {}, 'aliases': {}}

    @staticmethod
    def _key(data, ref, writing=False):
        primary, alias = ref
        owner = data['aliases'].get(alias)
        if not primary:
            return (owner or alias) if owner is not False else ''
        if alias and writing:
            if owner is None:
                data['aliases'][alias] = primary
                previous = data['choices'].pop(alias, {})
                if previous:
                    data['choices'].setdefault(primary, {}).update(previous)
            elif owner != primary:
                data['aliases'][alias] = False  # same title, different catalogue IDs
        if not writing and owner is None and primary not in data['choices']:
            return alias
        return primary

    def get(self, ref):
        with _lock:
            data = self._read()
            return data['choices'].get(self._key(data, ref), {})

    def update(self, ref, changes):
        if not changes:
            return
        with _lock:
            data = self._read()
            key = self._key(data, ref, writing=True)
            if not key:
                return
            data['choices'].setdefault(key, {}).update(changes)
            folder = os.path.dirname(self.path)
            os.makedirs(folder, exist_ok=True)
            fd, tmp = tempfile.mkstemp(prefix='tracks-', dir=folder)
            try:
                with os.fdopen(fd, 'w', encoding='utf-8') as file:
                    json.dump(data, file, ensure_ascii=False)
                os.replace(tmp, self.path)
            finally:
                if os.path.exists(tmp):
                    os.unlink(tmp)


def _language(track):
    lang = str(track.get('language') or '').lower().replace('_', '-').split('-')[0]
    return _language_alias.get(lang, lang if lang != 'und' else '')


def _descriptor(track):
    return {'language': _language(track), 'name': _text(track.get('name')),
            'channels': track.get('channels') or 0, 'forced': subtitlepolicy.is_forced(track)}


def select_track(preferred, tracks, subtitles=False):
    best = None
    for track in tracks:
        index = track.get('index')
        if type(index) is not int or index < 0:
            continue
        desc = _descriptor(track)
        if subtitles and desc['forced'] != preferred.get('forced', False):
            continue
        same_language = bool(preferred.get('language') and desc['language'] == preferred['language'])
        same_name = bool(preferred.get('name') and desc['name'] == preferred['name'])
        if not same_language and not (same_name and (not desc['language'] or not preferred.get('language'))):
            continue
        score = 4 * same_language + 2 * same_name + int(desc['channels'] == preferred.get('channels'))
        if best is None or score > best[0]:
            best = (score, index)
    return best[1] if best else None


def apply(player, saved, properties):
    """Apply matching tracks only; explicit subtitle choices beat Forced defaults."""
    if saved.get('audio'):
        idx = select_track(saved['audio'], properties.get('audiostreams') or [])
        if idx is not None:
            player.setAudioStream(idx)
    sub = saved.get('subtitle')
    subtitles = properties.get('subtitles') or []
    if sub == 'off':
        player.showSubtitles(False)
    elif sub:
        idx = select_track(sub, subtitles, subtitles=True)
        if idx is not None:
            player.setSubtitleStream(idx)
        player.showSubtitles(idx is not None)
    else:
        idx = subtitlepolicy.italian_forced(subtitles)
        if idx is not None:
            player.setSubtitleStream(idx)
            player.showSubtitles(True)


def selection(properties):
    result = {}
    audio = properties.get('currentaudiostream') or {}
    if _language(audio) or _text(audio.get('name')):
        result['audio'] = _descriptor(audio)
    if properties.get('subtitleenabled') is False and properties.get('subtitles'):
        result['subtitle'] = 'off'
    elif properties.get('subtitleenabled') is True:
        sub = properties.get('currentsubtitle') or {}
        if _language(sub) or _text(sub.get('name')):
            result['subtitle'] = _descriptor(sub)
    return result


def watch(player, ref, legacy=None, expected_path=None):
    """Observe native player controls after initial selection, without touching Live."""
    if not any(ref):
        return
    import xbmc
    from platformcode import config
    global _owner
    owner = object()
    _owner = owner
    monitor = xbmc.Monitor()
    store = Store(os.path.join(config.get_data_path(), 'track_preferences.json'))

    def finished():
        return (_owner is not owner or monitor.abortRequested() or
                any(getattr(player, name).is_set() for name in
                    ('playback_failed', 'playback_stopped', 'playback_ended')))

    def properties():
        response = xbmc.executeJSONRPC(json.dumps({'jsonrpc': '2.0', 'id': 1,
            'method': 'Player.GetProperties', 'params': {'playerid': 1, 'properties': _properties}}))
        return json.loads(response).get('result') or {}

    # onAVStarted can precede observer creation, so accept readable tracks as fallback.
    for attempt in range(75):
        if finished():
            return
        try:
            if player.isPlayingVideo():
                path = player.getPlayingFile()
                if not expected_path or path == expected_path:
                    initial = properties()
                    if initial.get('audiostreams') and (player.av_started.is_set() or attempt >= 3):
                        break
        except (RuntimeError, ValueError):
            pass
        monitor.waitForAbort(0.2)
    else:
        return
    if finished():
        return
    saved = dict(legacy or {}, **store.get(ref))
    apply(player, saved, initial)
    if monitor.waitForAbort(0.4) or finished():
        return
    previous = selection(properties())
    while not finished() and player.isPlayingVideo() and player.getPlayingFile() == path:
        if monitor.waitForAbort(0.4) or finished() or not player.isPlayingVideo():
            return
        if player.getPlayingFile() != path:
            return
        now = selection(properties())
        changed = {key: value for key, value in now.items() if key in previous and previous[key] != value}
        if changed and not finished():
            store.update(ref, changed)
        previous.update(now)
