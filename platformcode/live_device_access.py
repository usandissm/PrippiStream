"""Per-installation Live approval. No shared credentials in the addon package."""
import json
import os
import platform
import re
import secrets
from pathlib import Path
from urllib.error import HTTPError
from urllib.request import HTTPRedirectHandler, Request, build_opener

BASE = 'https://prippistream-live.prippistream-profiles.workers.dev/v1/devices'
FORMAT = re.compile(r'[A-Za-z0-9_-]{43}')


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None


def data_path():
    from platformcode import config
    return Path(config.get_data_path())


def token_at(name):
    try:
        value = (data_path() / name).read_text(encoding='ascii').strip()
        return value if FORMAT.fullmatch(value) else ''
    except (OSError, UnicodeError):
        return ''


def catalog_tokens():
    active = token_at('live-device.token')
    return list(dict.fromkeys(filter(None, (token_at('live-device.pending.token'),
        active or token_at('live-catalog.token')))))


def playback_token():
    return token_at('live-device.token') or token_at('live-play.token')


def promote(token):
    # A different/newer pending request must never be overwritten by an old reply.
    if token and token_at('live-device.pending.token') == token:
        (data_path() / 'live-device.pending.token').replace(data_path() / 'live-device.token')


def device_label():
    return re.sub(r'[^\w .()-]', ' ', 'Kodi ' + (platform.node() or platform.system()),
                  flags=re.UNICODE).replace('_', ' ').strip()[:60] or 'Kodi'


def communicate(request=False, opener=None):
    pending = token_at('live-device.pending.token')
    active = token_at('live-device.token')
    token = pending or active
    if not token and not request:
        return {'state': 'configured' if token_at('live-catalog.token') and playback_token() else 'not_requested'}
    if not token:
        token = secrets.token_urlsafe(32)
        directory = data_path()
        directory.mkdir(parents=True, exist_ok=True)
        temporary = directory / 'live-device.pending.tmp'
        fd = os.open(str(temporary), os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
        with os.fdopen(fd, 'w', encoding='ascii') as handle:
            handle.write(token)
        temporary.replace(directory / 'live-device.pending.token')
    headers = {'Authorization': 'Bearer ' + token, 'User-Agent': 'PrippiStream-Live/1.0'}
    body = None
    if request:
        from platformcode.live_proof import enrollment
        headers['X-Prippi-Enroll'] = enrollment()
        headers['Content-Type'] = 'application/json'
        body = json.dumps({'label': device_label()}).encode('utf8')
    req = Request(BASE + ('/request' if request else '/status'), data=body, headers=headers)
    try:
        with (opener or build_opener(NoRedirect())).open(req, timeout=5) as response:
            raw = response.read(4097)
        if len(raw) > 4096:
            raise ValueError('Invalid Live response')
        result = json.loads(raw)
        if not isinstance(result, dict) or result.get('state') not in (
                'pending', 'approved', 'revoked', 'expired', 'unknown', 'not_requested'):
            raise ValueError('Invalid Live response')
        return result
    except HTTPError as error:
        if error.code == 429:
            error.close()
            return {'state': 'busy'}
        raise


def setup():
    import xbmcgui
    action = xbmcgui.Dialog().select('Accesso Live', ['Richiedi accesso dalla dashboard', 'Controlla approvazione'])
    if action < 0:
        return
    try:
        result = communicate(request=action == 0)
        state = result['state']
        if state == 'approved':
            # Promote only after the approved identity also fetches a valid catalogue.
            from platformcode import live_catalog
            live_catalog.refresh(reserved=True)
            message = 'Accesso approvato. I canali si aggiornano automaticamente; se necessario riapri PrippiStream.'
        else:
            message = {
                'pending': 'Richiesta inviata per %s. Approva questo dispositivo nella dashboard, poi scegli Controlla approvazione. Non occorre inserire codici.' % device_label(),
                'configured': 'Questa installazione ha già un accesso Live configurato.',
                'not_requested': 'Scegli Richiedi accesso e approva il dispositivo dalla dashboard.',
                'unknown': 'Richiesta non presente o scaduta. Scegli Richiedi accesso.',
                'expired': 'Richiesta scaduta. Scegli Richiedi accesso.',
                'revoked': 'Accesso revocato. Contatta il gestore della dashboard.',
                'busy': 'Troppe richieste in attesa. Riprova più tardi.',
            }[state]
        xbmcgui.Dialog().ok('Accesso Live', message)
    except (OSError, ValueError, KeyError):
        xbmcgui.Dialog().ok('Accesso Live', 'Servizio non raggiungibile. Riprova più tardi; la configurazione esistente è stata mantenuta.')
