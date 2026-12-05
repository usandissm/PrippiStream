"""Standalone network resolver. No Kodi imports or RPC; never log stream URLs."""
import re
import time
import requests as _requests

def logga(*args):
    pass

class ProbeDeadline(BaseException):
    pass

class BoundedSession(_requests.Session):
    def __init__(self):
        super().__init__()
        self.deadline = time.monotonic() + 30
    def request(self, method, url, **kwargs):
        remaining = self.deadline - time.monotonic()
        if remaining <= 0:
            raise ProbeDeadline()
        kwargs["timeout"] = min(float(kwargs.get("timeout", 5)), remaining)
        return super().request(method, url, **kwargs)

class requests:
    Session = BoundedSession

def _is_defaced_kodi(body):
    """True se la playlist e' la fake PNG-HLS 'HACKERMAN' (TS nascosto nei
    PNG, giocabile solo dal player custom del sito, non da Kodi/ffmpeg)."""
    if not body:
        return False
    low = body[:16000].lower()
    return ("hackerman" in low or "null367" in low or "tiktokcdn" in low)

_DADDY_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/146.0.0.0 Safari/537.36 OPR/130.0.0.0"

# edge+slug -> (token, deadline monotonic). Il token e' breve e legato all'IP.
_PREMIUM_TOKENS = {}
_PREFERRED_ROUTE = {}

def _premium_parts(url):
    """(edge, slug) per playlist premium edge: https://edge.host/premiumNNN/index.m3u8"""
    try:
        m = re.match(r"^(?P<edge>https?://[^/]+)/(?P<slug>premium\d+)/index\.m3u8$", (url or "").split("?", 1)[0])
        return (m.group("edge"), m.group("slug")) if m else None
    except Exception:
        return None

def _premium_playlist_url(session, playlist_url, force=False):
    """Attacca/rinnova il token (?t=) richiesto dalle playlist premium edge.

    L'edge serve la playlist solo con un token breve legato all'IP, preso da
    {edge}/api/playlist-token?slug=... (Origin/Referer https://dembed.st).
    Fix EasyProxy 6155511d.
    """
    import time as _t
    try:
        from urllib.parse import parse_qsl, urlencode
        parts = _premium_parts(playlist_url)
        if not parts:
            return playlist_url
        edge, slug = parts
        key = (edge, slug)
        now = _t.monotonic()
        cached = _PREMIUM_TOKENS.get(key)
        tok = cached[0] if (cached and not force and cached[1] > now) else None
        if not tok:
            hdrs = {'user-agent': _DADDY_UA, 'accept': '*/*',
                    'Referer': 'https://dembed.st/', 'Origin': 'https://dembed.st'}
            r = session.get(edge + "/api/playlist-token?slug=" + slug, headers=hdrs, timeout=5)
            j = r.json()
            tok = str(j.get("token") or "").strip()
            if not tok:
                return playlist_url
            ttl = max(20.0, float(j.get("ttl") or 120))
            _PREMIUM_TOKENS[key] = (tok, now + ttl * 0.5)
        base, _, query = playlist_url.partition("?")
        params = [(k, v) for k, v in parse_qsl(query, keep_blank_values=True)
                  if k.lower() not in ("t", "_")]
        params.append(("t", tok))
        return base + "?" + urlencode(params)
    except Exception:
        return playlist_url

def _strip_fake_png(data):
    """TS nascosto in un PNG/WebP (stessa logica del proxy EasyProxy)."""
    if not data:
        return data
    if data[:1] == b"\x47":
        return data
    if data.startswith(b"\x89PNG\r\n\x1a\n") or (data[:4] == b"RIFF" and data[8:12] == b"WEBP"):
        limit = min(4096, max(0, len(data) - 188))
        for i in range(limit):
            if data[i] == 0x47 and data[i + 188] == 0x47:
                payload = data[i:]
                if len(payload) > 376 and payload[376] != 0x47:
                    continue
                return payload
    return data

def _ts_video_payload(data):
    """True se il TS contiene PES video (00 00 01 E0..EF). Port EasyProxy 26f9c9ee."""
    audio = False
    unknown = False
    for offset in range(0, len(data) - 187, 188):
        packet = data[offset:offset + 188]
        if packet[0] != 0x47 or packet[1] & 0x80 or packet[3] & 0xC0:
            return None
        if not packet[1] & 0x40 or not packet[3] & 0x10:
            continue
        start = 5 + packet[4] if packet[3] & 0x20 else 4
        payload = packet[start:]
        if len(payload) < 4:
            unknown = True
            continue
        if payload[:3] != b"\x00\x00\x01":
            continue
        stream_id = payload[3]
        if 0xE0 <= stream_id <= 0xEF:
            return True
        if 0xC0 <= stream_id <= 0xDF:
            audio = True
        else:
            unknown = True
    return False if (audio and not unknown) else None

def _segment_carries_video(session, segment_url, headers, timeout=8, encrypted=False):
    """Probe bounded: TS nativo con video PES; PNG/WebP spacchettato in memoria."""
    try:
        max_bytes = 16 * 1024 * 1024
        with session.get(segment_url, headers=headers, timeout=timeout, stream=True) as r:
            if r.status_code not in (200, 206):
                return False
            hb = bytearray()
            for chunk in r.iter_content(4096):
                hb.extend(chunk)
                if len(hb) >= 4096:
                    break
            hb = bytes(hb)
            if not hb:
                return False
            if encrypted:
                return True
            low = (segment_url or "").lower()
            is_image = (hb.startswith(b"\x89PNG\r\n\x1a\n")
                        or (hb[:4] == b"RIFF" and hb[8:12] == b"WEBP")
                        or ".image" in low or "tiktokcdn" in low or "~tplv-" in low)
            if is_image:
                data = bytearray(hb)
                for chunk in r.iter_content(65536):
                    data.extend(chunk)
                    if len(data) > max_bytes:
                        return False
                blob = _strip_fake_png(bytes(data))
                if len(blob) < 377 or blob[0] != 0x47 or blob[188] != 0x47:
                    return False
                return _ts_video_payload(blob) is not False
            if hb[:1] != b"\x47":
                return True  # fMP4/altro: basta il check HTTP
            data = bytearray(hb)
            pending = hb
            for chunk in r.iter_content(65536):
                data.extend(chunk)
                pending += chunk
                if len(data) > max_bytes:
                    return False
                complete = len(pending) // 188 * 188
                ev = _ts_video_payload(pending[:complete])
                if ev is True:
                    return True
                pending = pending[complete:]
            return _ts_video_payload(bytes(data)) is not False
    except Exception:
        return False

def _inherit_query(absolute_url, base_url):
    """Il CDN mette il token nella playlist e lista URI relativi: urljoin lo perde."""
    from urllib.parse import urlparse as _up
    p = _up(absolute_url)
    if p.query:
        return absolute_url
    bq = _up(base_url).query
    if not bq:
        return absolute_url
    return p._replace(query=bq).geturl()

def _first_media_uri(body, base_url, want_playlist):
    from urllib.parse import urljoin
    for raw in (body or "").splitlines():
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        low = line.lower().split("?")[0].split("#")[0]
        if (low.endswith(".m3u8")) == want_playlist:
            return _inherit_query(urljoin(base_url, line), base_url)
    return None

def _validate_stream_video(session, playlist_url, body, referer):
    """master -> variant -> primo segmento: deve avere video PES (anti schermo verde)."""
    try:
        hdrs = {'user-agent': _DADDY_UA, 'accept': '*/*', 'Referer': referer, 'Origin': referer[:-1]}
        cur_url, cur_body = playlist_url, body
        if "#EXTINF" not in body:
            v = _first_media_uri(body, playlist_url, want_playlist=True)
            if not v:
                return False
            v = _premium_playlist_url(session, v)
            rv = session.get(v, headers=hdrs, timeout=6)
            if rv.status_code != 200:
                return False
            cur_body, cur_url = rv.text, v
            if "#EXTM3U" not in cur_body[:8000]:
                return False
        seg = _first_media_uri(cur_body, cur_url, want_playlist=False)
        if not seg:
            return False
        encrypted = bool(re.search(r'#EXT-X-KEY:[^\n]*METHOD=(?!NONE\b)', cur_body))
        return _segment_carries_video(session, seg, hdrs, timeout=8, encrypted=encrypted)
    except Exception:
        return False

def _decode_barecrop_econfig(enc):
    """Decodifica window._econfig - fix per nuovo player Barecrop (come EasyProxy)"""
    import base64, math, json
    try:
        if not enc:
            return None
        s = base64.b64decode(enc).decode("latin1")
        n = 4
        order = [2, 0, 3, 1]
        chunk_len = math.ceil(len(s) / n)
        parts = [s[i * chunk_len:(i + 1) * chunk_len] for i in range(n)]
        arr = [""] * n
        for i, o in enumerate(order):
            a = str(parts[i])
            if len(a) < 4:
                return None
            a = a[:3] + a[4:]
            arr[o] = base64.b64decode(a).decode("latin1")
        final = base64.b64decode("".join(arr)).decode("utf-8", errors="ignore")
        cfg = json.loads(final)
        if isinstance(cfg, dict):
            url = cfg.get("stream_url") or cfg.get("stream_url_nop2p")
            if isinstance(url, str) and url.startswith("http"):
                return url.strip()
        return None
    except Exception:
        return None

def daddyCode(codeIn=None, evidence=None, video_check=None):
    import re, json, base64, time
    video_urls = []

    ua = _DADDY_UA

    if not codeIn:
        return video_urls

    try:
        # EasyProxy main: P2 (cast, TS pulito) per primo; P1 (stream) poi.
        # Eccezione 861: P1 primo (il P2 dell'861 ha video non decodificabile).
        origins = ["https://thedaddy.pk", "https://thedaddy.li", "https://dlhd.pk", "https://dlhd.st"]
        players = ["cast", "stream", "watch", "plus", "casting", "player", "hub"]
        preferred = dict(_PREFERRED_ROUTE)
        if time.monotonic() - preferred.get('at', -3600) < 1800:
            origin = preferred.get('origin')
            player = preferred.get('player')
            if origin in origins:
                origins.remove(origin)
                origins.insert(0, origin)
            if player in players:
                players.remove(player)
                players.insert(0, player)
        if str(codeIn) == "861":
            players = ["stream", "cast", "watch", "plus", "casting", "player", "hub"]

        session = requests.Session()
        session.headers.update({"User-Agent": ua})
        host_backoff = {}
        seen_iframes = set()

        def _host_limited(url):
            from urllib.parse import urlparse as _up
            return time.monotonic() < host_backoff.get((_up(url).hostname or "").lower(), 0)

        def _mark_limited(url, resp):
            from urllib.parse import urlparse as _up
            host = (_up(url).hostname or "").lower()
            raw = str(resp.headers.get("Retry-After") or "").strip()
            try:
                secs = float(raw) if raw else 5.0
            except ValueError:
                secs = 5.0
            host_backoff[host] = time.monotonic() + max(1.0, min(secs, 60.0))
            logga(f"DADDY {host} rate-limited {secs:.0f}s")

        def _decode_player_page(page_data):
            """_econfig -> atob -> const SRC -> m3u8 generico."""
            cand = None
            m_cfg = re.search(r"window\._econfig\s*=\s*['\"]([^'\"]{100,})['\"]", page_data)
            if m_cfg:
                cand = _decode_barecrop_econfig(m_cfg.group(1))
                if cand:
                    logga(f"DADDY _econfig decoded {cand[:80]}")
            if not cand:
                m_atob = re.findall("window.atob\\('(.*?)'\\)", page_data)
                if m_atob:
                    try:
                        cand = base64.b64decode(m_atob[0]).decode("utf-8")
                        logga(f"DADDY atob decoded {cand[:80]}")
                    except Exception:
                        cand = None
            if not cand:
                m_src = re.search(r"(?:const|let|var)\s+SRC\s*=\s*[\"'](https?://[^\"']+?)[\"']", page_data)
                if m_src:
                    cand = m_src.group(1).strip()
                    logga(f"DADDY const SRC {cand[:80]}")
            if not cand:
                m_m3u8 = re.search(r"https?://[^\s'\"<>\\]+\.m3u8[^\s'\"<>\\]*", page_data)
                if m_m3u8:
                    cand = m_m3u8.group(0)
                    logga(f"DADDY generic m3u8 {cand[:120]}")
            return cand

        # Player attivo del sito (iframe #playerFrame), best effort
        try:
            wr = session.get("https://dlive.sx/watch.php?id=" + str(codeIn),
                             headers={'user-agent': ua, 'accept': '*/*', 'Referer': 'https://dlive.sx/'}, timeout=5)
            if wr.status_code == 200:
                mf = re.search(r'<iframe[^>]*id="playerFrame"[^>]*src="([^"]+)"', wr.text)
                if mf:
                    for p in players:
                        if ("/" + p + "/stream-") in mf.group(1):
                            if p != players[0]:
                                players.remove(p)
                                players.insert(0, p)
                                logga(f"DADDY active player {p}")
                            break
        except Exception:
            pass

        link = None
        dadUrl = None
        for origin in origins:
            if link:
                break
            origin_ok = False
            for player in players:
                try:
                    from urllib.parse import urlparse as _up, urljoin as _uj
                    pUrl = origin + "/" + player + "/stream-" + codeIn + ".php"
                    if _host_limited(pUrl):
                        continue
                    resp = session.get(pUrl, headers={'user-agent': ua, 'accept': '*/*', 'Referer': origin + '/'}, timeout=6)
                    if resp.status_code == 429:
                        _mark_limited(pUrl, resp)
                        continue
                    if resp.status_code != 200:
                        logga(f"DADDY {player}@{origin} status {resp.status_code}")
                        continue
                    origin_ok = True
                    m = re.findall('<iframe src="(.*?)"', resp.text)
                    if not m:
                        logga(f"DADDY no iframe {player}@{origin}")
                        continue
                    iframe = m[0]
                    if iframe.startswith("//"):
                        iframe = _up(pUrl).scheme + ":" + iframe
                    elif iframe.startswith("/"):
                        iframe = _uj(pUrl, iframe)
                    if iframe in seen_iframes:
                        continue
                    seen_iframes.add(iframe)
                    rd = session.get(iframe, headers={'user-agent': ua, 'accept': '*/*', 'Referer': pUrl, 'Origin': origin}, timeout=6)
                    if rd.status_code == 429:
                        _mark_limited(iframe, rd)
                        continue
                    if rd.status_code != 200:
                        logga(f"DADDY iframe {iframe} status {rd.status_code}")
                        continue
                    cand = _decode_player_page(rd.text)
                    if not cand:
                        # secondo livello (iframe dentro l'iframe), una volta
                        m2 = re.findall('<iframe src="(.*?)"', rd.text)
                        if m2:
                            iframe2 = m2[0]
                            if iframe2.startswith("//"):
                                iframe2 = _up(iframe).scheme + ":" + iframe2
                            elif iframe2.startswith("/"):
                                iframe2 = _uj(iframe, iframe2)
                            if iframe2 not in seen_iframes:
                                seen_iframes.add(iframe2)
                                try:
                                    rd2 = session.get(iframe2, headers={'user-agent': ua, 'accept': '*/*', 'Referer': iframe}, timeout=6)
                                    if rd2.status_code == 200:
                                        cand = _decode_player_page(rd2.text)
                                        if cand:
                                            iframe = iframe2
                                except Exception:
                                    pass
                    if not cand:
                        logga(f"DADDY no stream URL {player}@{origin}")
                        continue
                    # playlist premium edge: serve il token (?t=)
                    cand = _premium_playlist_url(session, cand)
                    arrI = iframe.split("/")
                    refI = arrI[0] + "//" + arrI[2] + "/"

                    def _get_master(u):
                        return session.get(u, headers={'user-agent': ua, 'accept': '*/*', 'Referer': refI, 'Origin': refI[:-1]}, timeout=6)

                    rm = _get_master(cand)
                    if rm.status_code == 403 and _premium_parts(cand):
                        cand = _premium_playlist_url(session, cand, force=True)
                        rm = _get_master(cand)
                    if rm.status_code == 429:
                        _mark_limited(cand, rm)
                        continue
                    if rm.status_code != 200:
                        if evidence is not None:
                            evidence.add(('playlist', rm.status_code))
                        logga(f"DADDY master {rm.status_code} {player}@{origin}")
                        continue
                    body = rm.text
                    if _is_defaced_kodi(body):
                        # PNG-HLS "HACKERMAN": senza unwrap (no service) si passa oltre
                        logga(f"DADDY defaced playlist, skip {player}@{origin}")
                        continue
                    if "#EXTM3U" not in body[:8000]:
                        logga(f"DADDY not a playlist {player}@{origin}")
                        continue
                    if not _validate_stream_video(session, cand, body, refI):
                        if evidence is not None:
                            evidence.add(('segmento', None))
                        logga(f"DADDY no video PES {player}@{origin}")
                        continue
                    if video_check is not None and not video_check(cand, {'Referer': refI, 'Origin': refI[:-1], 'User-Agent': ua}):
                        if evidence is not None:
                            evidence.add(('video', None))
                        continue
                    link = cand
                    _PREFERRED_ROUTE.update(origin=origin, player=player, at=time.monotonic())
                    dadUrl = iframe
                    logga(f"DADDY using {player}@{origin}")
                    break
                except Exception as e:
                    logga(f"DADDY {player}@{origin} exception {e}")
                    if isinstance(e, (_requests.exceptions.ConnectionError, _requests.exceptions.Timeout)) and not origin_ok:
                        break  # another path cannot repair a DNS/connect failure
                    continue
            if not origin_ok:
                logga(f"DADDY origin {origin} non raggiungibile")
                continue
            if link:
                break

        if not link:
            logga(f"DADDY no working stream for {codeIn}")
            video_urls.append(("ignoreMe", f"[COLOR red]No stream found for {codeIn}[/COLOR]", "No link", "https://clipart-library.com/image_gallery2/Television-Free-Download-PNG.png"))
            return video_urls

        arrU = dadUrl.split("/")
        refe = arrU[0]+"//"+arrU[2]+"/"
        org = arrU[0]+"//"+arrU[2]

        m3u8 = link + "|referer=" + refe + "&origin=" + org + "&user-agent=" + ua
        mpd = link + "|0000|Mozilla|referer=" + refe + "&origin=" + org + "&user-agent=" + ua

        jsonText='{"SetViewMode":"50","items":['
        jsonText = jsonText + '{"title":"[COLOR lime]PLAY STREAM '+codeIn+'[/COLOR] [COLOR gold](DIRECT)[/COLOR]","link":"'+m3u8+'",'
        jsonText = jsonText + '"thumbnail":"https://i.imgur.com/8EL6mr3.png",'
        jsonText = jsonText + '"fanart":"https://www.stadiotardini.it/wp-content/uploads/2016/12/mandrakata.jpg",'
        jsonText = jsonText + '"info":"by MandraKodi"},'
        jsonText = jsonText + '{"title":"[COLOR orange]PLAY STREAM '+codeIn+'[/COLOR] [COLOR gold](FFMPEG)[/COLOR]","ffmpeg_link":"'+m3u8+'",'
        jsonText = jsonText + '"thumbnail":"https://i.imgur.com/8EL6mr3.png",'
        jsonText = jsonText + '"fanart":"https://www.stadiotardini.it/wp-content/uploads/2016/12/mandrakata.jpg",'
        jsonText = jsonText + '"info":"by MandraKodi"},'
        jsonText = jsonText + '{"title":"[COLOR magenta]PLAY STREAM '+codeIn+'[/COLOR] [COLOR gold](IS)[/COLOR]","myresolve":"amstaff@@'+mpd+'",'
        jsonText = jsonText + '"thumbnail":"https://i.imgur.com/8EL6mr3.png",'
        jsonText = jsonText + '"fanart":"https://www.stadiotardini.it/wp-content/uploads/2016/12/mandrakata.jpg",'
        jsonText = jsonText + '"info":"by MandraKodi"}'
        jsonText = jsonText + "]}"
        logga('JSON-DADDY: '+jsonText)
        video_urls.append((jsonText, "PLAY VIDEO", "No info", "noThumb", "json"))
        return video_urls
    except Exception as e:
        logga(f"DADDY exception for {codeIn}: {e}")
        import traceback
        pass
        video_urls.append(("ignoreMe", f"[COLOR red]Error for {codeIn}[/COLOR]", "No link", "https://clipart-library.com/image_gallery2/Television-Free-Download-PNG.png"))
        return video_urls


def check_channel(code, video_check=None):
    """Resolve and validate the shared stream, without starting a player."""
    if not re.fullmatch(r"[0-9]{1,8}", str(code)):
        return "missing", "Identificatore canale non valido", {}
    evidence = set()
    expired = False
    try:
        entries = daddyCode(str(code), evidence, video_check)
    except ProbeDeadline:
        entries = []
        expired = True
    for entry in entries:
        if len(entry) >= 5 and entry[4] == "json":
            return "online", ("Video decodificato per almeno 3 secondi" if video_check
                              else "Playlist e segmento video verificati direttamente"), {}
    details = []
    codes = sorted(code for stage, code in evidence if stage == 'playlist')
    if codes:
        details.append('Playlist rifiutata o non disponibile: ' + ', '.join('HTTP %d' % code for code in codes))
    if ('segmento', None) in evidence:
        details.append('Playlist raggiunta, segmento video non verificato')
    if ('video', None) in evidence:
        details.append('Flusso raggiunto, decodifica video non riuscita')
    if expired:
        details.append('Budget di rete esaurito')
    return "unknown", ' · '.join(details) or "Nessuna playlist video verificata", {}

def resolve(code):
    """Resolve on the playback device; never reuse IP-bound server URLs."""
    if not re.fullmatch(r'[0-9]{1,8}', str(code)):
        return None
    found = []
    def accept(url, headers):
        found.append((url, dict(headers)))
        return True
    try:
        daddyCode(str(code), video_check=accept)
    except ProbeDeadline:
        pass
    return found[0] if found else None

