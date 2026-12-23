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
    from pathlib import Path
    from platformcode import config
    filename = 'live-catalog.token' if path == '/v2/catalog' else 'live-play.token'
    try:
        return (Path(config.get_data_path()) / filename).read_text(encoding='ascii').strip() == token
    except (OSError, UnicodeError):
        return False


def provider():
    from java import jclass
    return jclass('com.prippi.stream.DeviceProof')


def enrollment():
    return str(provider().enrollment())


def sign(message):
    try:
        return str(provider().proof(message))
    except Exception as exc:
        raise OSError('Device signature unavailable') from exc
