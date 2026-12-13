"""Content-addressed crest catalogue. Network only from the artwork worker."""
import hashlib
import json
import os
import re
import threading
import time
from urllib.request import Request, urlopen

BASE = 'https://prippistream-crests.prippistream-profiles.workers.dev/'
_index = None
_retry = 0
_busy = set()
_lock = threading.Lock()


def _read(name, maximum):
    request = Request(BASE + name, headers={'User-Agent':'PrippiStream-Android/1.0'})
    with urlopen(request, timeout=8) as response:
        data = response.read(maximum + 1)
    if not data or len(data) > maximum:
        raise ValueError('invalid crest size')
    return data


def _decode(data):
    mapping = json.loads(data)
    if not isinstance(mapping, dict) or not mapping or not all(
        re.fullmatch('[a-f0-9]{24}', key) and isinstance(value, str) and
        re.fullmatch(r'[a-f0-9]{64}\.(png|jpg|gif|webp)', value)
        for key, value in mapping.items()
    ):
        raise ValueError('invalid crest catalogue')
    return mapping


def _write(path, data):
    with open(path + '.part', 'wb') as out:
        out.write(data)
    os.replace(path + '.part', path)


def load(folder):
    global _index, _retry
    if _index is not None:
        return
    path = os.path.join(folder, 'crest-index.json')
    now = time.time()
    if _index is None:
        try:
            with open(path, 'rb') as stream:
                _index = _decode(stream.read(1024 * 1024))
            _retry = min(now, os.path.getmtime(path)) + 86400
        except (OSError, ValueError):
            _index = {}

def refresh(folder):
    global _index, _retry
    load(folder)
    path = os.path.join(folder, 'crest-index.json')
    now = time.time()
    if now < _retry:
        return
    _retry = now + 900
    try:
        raw = _read('index.json', 1024 * 1024)
        updated = _decode(raw)
        _write(path, raw)
        _index = updated
        _retry = now + 86400
    except (OSError, ValueError):
        pass


def lookup(folder, key, fetch=False):
    load(folder)
    name = (_index or {}).get(key)
    if not name:
        return ''
    path = os.path.join(folder, name)
    if os.path.isfile(path):
        return path
    if not fetch:
        return ''
    with _lock:
        if name in _busy:
            return ''
        _busy.add(name)
    try:
        data = _read(name, 1024 * 1024)
        if hashlib.sha256(data).hexdigest() != name.split('.')[0]:
            return ''
        _write(path, data)
        return path
    except (OSError, ValueError):
        return ''
    finally:
        with _lock:
            _busy.discard(name)
