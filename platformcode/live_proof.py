"""Short-lived, per-installation requests. Never send proofs to redirects."""
import hashlib
import json
import re
import secrets
import time
from urllib.error import HTTPError
from urllib.request import HTTPRedirectHandler, Request, build_opener

ORIGIN = 'https://prippistream-live.prippistream-profiles.workers.dev'


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None


def open_signed(opener, request, timeout):
    if not request.full_url.startswith(ORIGIN + '/v1/'):
        raise ValueError('Unexpected destination')
    token = request.get_header('Authorization')[7:]
    path = request.full_url[len(ORIGIN):].replace('/v1/', '/v2/', 1)
    if path not in ('/v2/catalog', '/v2/play', '/v2/live/source', '/v2/fixtures/source'):
        raise ValueError('Unexpected action')
    if legacy(token, path):
        return opener.open(request, timeout=timeout)
    body = request.data
    digest = lambda b: hashlib.sha256(b).hexdigest()
    for attempt in range(2):
        stamp = str(int(time.time()))
        nonce = secrets.token_hex(16)
        msg = '\n'.join((request.get_method(), path, digest(token.encode()), stamp, nonce, digest(body or b'')))
        headers = dict(request.header_items())
        headers.update({'X-Prippi-Time': stamp, 'X-Prippi-Nonce': nonce,
                        'X-Prippi-Proof': sign(msg)})
        if attempt:
            headers['X-Prippi-Enroll'] = enrollment()
        try:
            return opener.open(Request(ORIGIN + path, data=body, headers=headers), timeout=timeout)
        except HTTPError as exc:
            if attempt or exc.code != 428:
                raise
            exc.close()


def selected(item):
    ref = getattr(item, 'sport_source_code', '') or getattr(item, 'sport_validated_code', '')
    if not re.fullmatch('ref_[0-9a-f]{32}', ref or ''):
        return item
    route = {'daddy':'dedi', 'mediahosting':'mediahosting', 'freeshot':'freeshot'}.get(item.sport_kind)
    if not route:
        return None
    from platformcode import live_catalog
    from platformcode.live_iptv_direct_local import play_token
    token = play_token()
    if not token:
        return None
    req = Request(ORIGIN + '/v1/live/source',
                  data=json.dumps(dict(route=route, ref=ref)).encode(),
                  headers={'Authorization':'Bearer ' + token, 'Content-Type':'application/json',
                           'User-Agent':'PrippiStream-Live/2.0'})
    try:
        with open_signed(build_opener(NoRedirect()), req, 5) as r:
            data = json.loads(r.read(16385))
        code = data['code']
        if not re.fullmatch('[a-zA-Z0-9_-]{1,128}', code):
            return None
        with live_catalog.LOCK:
            live_catalog.STATE.setdefault('resolvers', {})[route] = data.get('profile')
        return item.clone(sport_validated_code=code, sport_source_code=code, sport_par=code)
    except (OSError, ValueError, TypeError, KeyError):
        return None

def legacy(token, path):
    from platformcode.live_device_access import token_at
    return token == token_at('live-catalog.token' if path == '/v2/catalog' else 'live-play.token')


def _windows(data, protect):
    import ctypes as c
    class Blob(c.Structure):
        _fields_ = [('size', c.c_uint32), ('data', c.c_void_p)]
    buf = c.create_string_buffer(data)
    source = Blob(len(data), c.addressof(buf))
    dest = Blob()
    func = c.windll.crypt32.CryptProtectData if protect else c.windll.crypt32.CryptUnprotectData
    if not func(c.byref(source), None, None, None, None, 1, c.byref(dest)):
        raise OSError('Device protection failed')
    try:
        return c.string_at(dest.data, dest.size)
    finally:
        c.windll.kernel32.LocalFree(c.c_void_p(dest.data))


def _installation():
    import os
    from platformcode.live_device_access import data_path
    folder = data_path()
    folder.mkdir(parents=True, exist_ok=True)
    file = folder / 'device-proof-v2.key'
    if not file.exists():
        key = secrets.token_bytes(32)
        data = b'W' + _windows(key, True) if os.name == 'nt' else b'K' + key
        try:
            fd = os.open(str(file), os.O_CREAT | os.O_EXCL | os.O_WRONLY | getattr(os,'O_BINARY',0), 0o600)
        except FileExistsError:
            pass
        else:
            with os.fdopen(fd, 'wb') as handle:
                handle.write(data)
    blob = file.read_bytes()
    if blob[:1] == b'W' and os.name == 'nt':
        return _windows(blob[1:], False)
    if blob[:1] == b'K' and len(blob) == 33 and os.name != 'nt':
        return blob[1:]
    raise OSError('Invalid installation key')


def enrollment():
    return _installation().hex()


def sign(message):
    import hmac
    return hmac.new(_installation(), message.encode(), hashlib.sha256).hexdigest()
