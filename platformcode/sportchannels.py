# -*- coding: utf-8 -*-
"""
Live-channel rows for the Prippi-style home.

Two rows, same mechanics (instant bundled list + background refresh from the
mandrakodi public backend, bundled portrait posters, direct play with no
detail/trailer window):

  'sport' → "Sport Live": SKY Sport (sky@@ / NowTV ClearKey, freeshot fallback),
            Zona DAZN (freeshot), FIFA+ (iptv-org).
  'sky'   → "SKY": SKY entertainment + Sky Cinema (sky@@ / NowTV ClearKey).  The
            two +24 timeshift cinema channels exist only via daddyCode (dlhd.pk)
            and are resolved through PrippiStream's DoH resolver to bypass the
            Piracy-Shield DNS block.

Resolver kinds: 'sky', 'freeshot', 'daddycode'.

Self-contained: depends only on xbmc/xbmcgui, the stdlib, platformcode.config/
logger and (for daddyCode) core.resolverdns + lib.requests.
"""

import json
import os
import random
import re
import string
import threading
import time

try:
    from urllib.request import Request, urlopen
    from urllib.error import URLError, HTTPError
    from urllib.parse import urlparse, urlencode
    PY3 = True
except ImportError:  # py2
    from urllib2 import Request, urlopen, URLError, HTTPError
    from urllib import urlencode
    from urlparse import urlparse
    PY3 = False

import xbmc
import xbmcgui

from platformcode import config, logger, deviceprofile
from core.item import Item

# ── Backend / client identity ────────────────────────────────────────────────
_BACKEND = "https://test34344.herokuapp.com/filter.php"
_MANDRA_VERSION = "1.2.81"
_XOR_SECRET = "my_secret_key"

_CODE_SKY_RESOLVE = "A1A159"   # ?id=<channel> → encrypted manifest+keys
_CODE_SPORT_SKY = "A1A165"     # Sport SKY list (sky@@)
_CODE_SPORT_SKY2 = "A1A165A"   # Sport SKY 2 (freeshot/dazn)
_CODE_LIVE_SKY = "A1A260"      # LIVE → SKY list (sky@@)
_CODE_DADDY_IT = "A1A124"      # DaddyLive Italia list (daddyCode@@<id>) — auto-update source

# IPTV is intentionally disabled for public Live releases. Keep the legacy
# code below only as dormant migration code: it must not populate a row, warm
# up a provider, fetch a playlist or resolve a playback URL.
IPTV_LIVE_ENABLED = False
_IPTVORG_IT = ""

# NowTV referer/UA used for the ClearKey DASH streams.
_NOWTV_UA = ("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
             "(KHTML, like Gecko) Chrome/137.0.0.0 Safari/537.36")
_NOWTV_HOST = "https://www.nowtv.it"
_FREESHOT_REFERER = "https://thisnot.business/"

# Posters bundled inside the addon (portrait 4:5, logo centred on dark canvas).
_POSTER_DIR = ("special://home/addons/plugin.video.prippistream/"
               "resources/media/sport_posters/")


def _poster(par):
    fname = par.replace("+", "plus").replace(" ", "_")
    return _POSTER_DIR + fname + ".png"


def _logo_for(par, backend_logo=''):
    """Prefer our bundled portrait poster; fall back to the backend's logo for
    channels we don't ship art for (e.g. ones added upstream after release)."""
    return _poster(par) if par in _KNOWN_POSTERS else (backend_logo or '')


def _catalog_logo(channel):
    from platformcode.live_channel_name import channel_key
    import xbmcvfs

    title_key = channel_key(channel.get('title'))
    aliases = {'skytg24': 'tg24', 'skymtv': 'mtv', 'daznmh': 'dazn'}
    for key in (channel.get('_catalog_id'), aliases.get(title_key, title_key)):
        if key:
            key = aliases.get(key, 'dazn' if key == 'dazn_mh' else key)
            path = _poster(key)
            if xbmcvfs.exists(path):
                return path
    return channel.get('logo') or ''


# ── Static bundled lists — instant + resilient ───────────────────────────────
# 'fs' = freeshot fallback code (sport SKY only); None otherwise.
DEFAULT_SPORT = [
    {"title": u"Sky Sport 24",     "kind": "sky", "par": "skysport24",     "fs": "SkySport24IT"},
    {"title": u"Sky Sport Uno",    "kind": "sky", "par": "skysportuno",    "fs": "SkySportUnoIT"},
    {"title": u"Sky Sport Calcio", "kind": "sky", "par": "skysportcalcio", "fs": "SkySportCalcioIT"},
    {"title": u"Sky Sport Arena",  "kind": "sky", "par": "skysportarena",  "fs": "SkySportArenaIT"},
    {"title": u"Sky Sport Max",    "kind": "sky", "par": "skysportmax",    "fs": "SkySportMaxIT"},
    {"title": u"Sky Sport Tennis", "kind": "sky", "par": "skysporttennis", "fs": "SkySportTennisIT"},
    {"title": u"Sky Sport F1",     "kind": "sky", "par": "skysportf1",     "fs": "SkySportF1IT"},
    {"title": u"Sky Sport MotoGP", "kind": "sky", "par": "skysportmotogp", "fs": "SkySportMotoGPIT"},
    {"title": u"Sky Sport Basket", "kind": "sky", "par": "skysportbasket", "fs": "SkySportBasketIT"},
    {"title": u"Sky Sport Golf",   "kind": "sky", "par": "skysportgolf",   "fs": "SkySportGolfIT"},
    {"title": u"Sky Sport Legend", "kind": "sky", "par": "skysportlegend", "fs": None},
    {"title": u"Sky Sport Mix",    "kind": "sky", "par": "skysportmix",    "fs": None},
    {"title": u"Sky Sport 251",    "kind": "sky", "par": "skysport251",    "fs": None},
    {"title": u"Sky Sport 252",    "kind": "sky", "par": "skysport252",    "fs": None},
    {"title": u"Sky Sport 253",    "kind": "sky", "par": "skysport253",    "fs": None},
    {"title": u"Sky Sport 254",    "kind": "sky", "par": "skysport254",    "fs": None},
    {"title": u"Sky Sport 255",    "kind": "sky", "par": "skysport255",    "fs": None},
    {"title": u"Sky Sport 256",    "kind": "sky", "par": "skysport256",    "fs": None},
    {"title": u"Sky Sport 257",    "kind": "sky", "par": "skysport257",    "fs": None},
    {"title": u"Sky Sport 259",    "kind": "sky", "par": "skysport259",    "fs": None},
    {"title": u"Zona DAZN",        "kind": "freeshot", "par": "ZonaDAZN",  "fs": None},
]

# LIVE SKY (entertainment) + Sky Cinema, all via the reliable sky@@ ClearKey
# resolver, except the two +24 timeshift cinema channels (daddyCode/dlhd).
DEFAULT_SKY = [
    {"title": u"Sky TG24",            "kind": "sky", "par": "tg24",             "fs": None},
    {"title": u"Sky Uno",             "kind": "sky", "par": "skyuno",           "fs": None},
    {"title": u"Sky Uno +1",          "kind": "sky", "par": "skyunoplus",       "fs": None},
    {"title": u"Sky Atlantic",        "kind": "sky", "par": "skyatlantic",      "fs": None},
    {"title": u"Sky Serie",           "kind": "sky", "par": "skyserie",         "fs": None},
    {"title": u"Sky Collection",      "kind": "sky", "par": "skycollection",    "fs": None},
    {"title": u"Sky Investigation",   "kind": "sky", "par": "skyinvestigation", "fs": None},
    {"title": u"Sky Adventure",       "kind": "sky", "par": "skyadventure",     "fs": None},
    {"title": u"Sky Crime",           "kind": "sky", "par": "skycrime",         "fs": None},
    {"title": u"Sky Documentaries",   "kind": "sky", "par": "skydocumentaries", "fs": None},
    {"title": u"Sky Nature",          "kind": "sky", "par": "skynature",        "fs": None},
    {"title": u"History",             "kind": "sky", "par": "historychannel",   "fs": None},
    {"title": u"Comedy Central",      "kind": "sky", "par": "comedycentral",    "fs": None},
    {"title": u"Sky Arte",            "kind": "sky", "par": "skyarte",          "fs": None},
    {"title": u"MTV",                 "kind": "sky", "par": "mtv",              "fs": None},
]

# Sky Cinema candidates.  The sky@@ backend frequently serves a ClearKey whose
# KID does NOT match the Cinema stream (DRM "Missing KeyId" → won't play).  So
# these are added to the SKY row ONLY when a load-time probe confirms the key is
# currently valid (see _sky_channel_valid).  They are placed FIRST in the row.
CINEMA_CANDIDATES = [
    {"title": u"Sky Cinema Uno",       "kind": "sky", "par": "skycinemauno",        "fs": None},
    {"title": u"Sky Cinema Action",    "kind": "sky", "par": "skycinemaaction",     "fs": None},
    {"title": u"Sky Cinema Collection","kind": "sky", "par": "skycinemacollection", "fs": None},
    {"title": u"Sky Cinema Comedy",    "kind": "sky", "par": "skycinemacomedy",     "fs": None},
    {"title": u"Sky Cinema Drama",     "kind": "sky", "par": "skycinemadrama",      "fs": None},
    {"title": u"Sky Cinema Family",    "kind": "sky", "par": "skycinemafamily",     "fs": None},
    {"title": u"Sky Cinema Romance",   "kind": "sky", "par": "skycinemaromance",    "fs": None},
    {"title": u"Sky Cinema Suspense",  "kind": "sky", "par": "skycinemasuspense",   "fs": None},
]

# Backend-title overrides keyed by par: force a canonical display name regardless
# of what the backend returns (e.g. Sky Serie sometimes carries a date string;
# skyunoplus arrives with the same title as skyuno).
_TITLE_OVERRIDE = {
    "skyunoplus": u"SKY UNO +1",
    "skyserie":   u"SKY SERIE",
}

# Row definitions (label + bundled default + backend source).
_ROWS = {
    'sport': {'label': u'Sport Live', 'default': DEFAULT_SPORT},
    'sky':   {'label': u'SKY',        'default': DEFAULT_SKY},
    'tv':    {'label': u'TV',         'default': []},
}

# Pars for which we ship a bundled poster.
_KNOWN_POSTERS = set(c["par"] for c in DEFAULT_SPORT + DEFAULT_SKY + CINEMA_CANDIDATES) | {
    "skysport258",  # backend returns this par for Sky Sport Calcio (same logo as 257)
}

# Stable logical order for the merged SKY row.  Provider order is deliberately
# ignored: native ClearKey/Daddy items are inserted first, then IPTV fallbacks;
# this rank controls only their final visible position.
_SKY_ORDER = [
    'sky cinema uno', 'sky cinema uno +1', 'sky cinema uno +24',
    'sky cinema stories', 'sky cinema collection', 'sky cinema family',
    'sky cinema action', 'sky cinema suspense', 'sky cinema comedy',
    'sky cinema romance', 'sky cinema drama', 'sky cinema due',
    'sky cinema due +24',
    'sky tg24', 'sky uno', 'sky uno +1', 'sky atlantic', 'sky atlantic +1',
    'sky serie', 'sky collection', 'sky investigation', 'sky crime',
    'sky adventure', 'sky documentaries', 'sky nature', 'history',
    'comedy central', 'sky arte', 'mtv',
    # IPTV additions: keep timeshift channels directly after their base.
    'discovery', 'discovery giallo italia', 'sky comedy central',
    'crime + inv',
]
_SKY_RANK = dict((name, pos) for pos, name in enumerate(_SKY_ORDER))
_SKY_ALIASES = {
    'tg 24': 'sky tg24', 'sky tg 24': 'sky tg24',
    'uno': 'sky uno', 'sky uno hd': 'sky uno',
    'sky uno +1 hd': 'sky uno +1',
    'atlantic': 'sky atlantic', 'sky atlantic hd': 'sky atlantic',
    'sky atlantic +1 hd': 'sky atlantic +1',
    'serie': 'sky serie', 'collection': 'sky collection',
    'investigation': 'sky investigation', 'crime': 'sky crime',
    'adventure': 'sky adventure', 'documentaries': 'sky documentaries',
    'nature': 'sky nature', 'history channel': 'history',
    'comedy central': 'comedy central', 'arte': 'sky arte',
    'mtv italia': 'mtv',
}

def _sky_canonical_title(title):
    value = re.sub(r'\s+', ' ', str(title or '').lower()).strip()
    value = re.sub(r'\s*\[(?:flh|fhd|hd)\]\s*', ' ', value)
    value = re.sub(r'\s+(?:fhd|hd)$', '', value).strip()
    # IPTV providers spell time-shift suffixes inconsistently ("+ 1",
    # "+1", sometimes attached to the name).  Canonicalise them before
    # ranking so the base channel is always immediately followed by +1/+24.
    value = re.sub(r'\s*\+\s*24\b', ' +24', value)
    value = re.sub(r'\s*\+\s*1\b', ' +1', value)
    return _SKY_ALIASES.get(value, value)

def _sky_sort_key(ch):
    title = _sky_canonical_title(ch.get('title', ''))
    suffix = 0
    base = title
    if title.endswith(' +24'):
        base, suffix = title[:-4].rstrip(), 2
    elif title.endswith(' +1'):
        base, suffix = title[:-3].rstrip(), 1
    return (_SKY_RANK.get(base, 10000), suffix, title)

def _sport_canonical_title(title):
    """Canonical key used to merge native Sport and IPTV aliases.

    The backend calls the ClearKey channels ``SPORT UNO``/``SPORT 24`` while
    IPTV lists use ``Sky Sport Uno``/``Sky Sport 24``.  They are the same
    channel; native entries must win so an expired IPTV copy cannot shadow a
    working ClearKey route.
    """
    value = re.sub(r'\s+', ' ', str(title or '').lower()).strip()
    value = re.sub(r'\s*\[(?:flh|fhd|hd)\]\s*', ' ', value)
    value = re.sub(r'\s+(?:fhd|full hd|hd)$', '', value).strip()
    value = re.sub(r'^sky\s+', '', value)
    # Sky Sport NBA è il feed alternativo dello stesso canale Basket: se il
    # ClearKey nativo è online prevale; se è assente, l'IPTV resta disponibile
    # come backup senza creare una seconda tessera duplicata.
    if value in ('sport nba', 'nba'):
        value = 'sport basket'
    return value

def _iptv_logo(title, remote=''):
    """Reuse the same high-resolution bundled poster whenever an IPTV title
    maps to a channel already branded by Prippi; otherwise keep its remote art."""
    clean_title = re.sub(r'\s*\((?:buffering)\)\s*', ' ',
                         str(title or ''), flags=re.I)
    clean_title = re.sub(r'\b(?:exclusive|exclsuive)\b', ' ', clean_title,
                         flags=re.I)
    clean_title = re.sub(r'\s+', ' ', clean_title).strip()
    raw_slug = re.sub(r'[^a-z0-9+]+', '', clean_title.lower())
    slug = raw_slug
    aliases = {
        'nature': 'skynature', 'documentaries': 'skydocumentaries',
        'atlantic': 'skyatlantic', 'arte': 'skyarte', 'mtvitalia': 'mtv',
        'collection': 'skycollection', 'investigation': 'skyinvestigation',
        'adventure': 'skyadventure', 'crime': 'skycrime', 'tg24': 'tg24',
        'history': 'historychannel', 'historychannel': 'historychannel',
        'skycomedycentral': 'comedycentral', 'crime+inv': 'crimeinv',
        'crimeandinvestigation': 'crimeinv', 'discoverychannel': 'discovery',
        'discoverygialloitalia': 'discoverygialloitalia',
        'zonadazn': 'ZonaDAZN', 'zonadaznseriea': 'ZonaDAZN',
        'zonaseriea': 'ZonaDAZN',
        'dazndirettagoalseriea': 'ZonaDAZN',
        'dazndirettagoalserieb': 'ZonaDAZN',
        'zonagoalseriea': 'ZonaDAZN', 'zonagoalserieb': 'ZonaDAZN',
        'eventicalcioamazonprime': 'primevideo',
        'eventinapolicalcio': 'napoli',
        'eurosport1': 'eurosport1', 'eurosport2': 'eurosport2',
        'skyacisporttv': 'acisporttv', 'acisporttv': 'acisporttv',
        'supertennis': 'supertennis', 'ufctv': 'ufctv',
        'skysportnba': 'skysportbasket',
    }
    slug = aliases.get(slug, slug)
    if raw_slug.startswith('championsleagueinfinity'):
        slug = 'championsinfinity'
    elif raw_slug.startswith('molatvcalcio'):
        slug = 'molatv'
    elif raw_slug.startswith('skysportbar'):
        slug = 'skysport'
    elif raw_slug.startswith('dazn'):
        # I quattro lineari hanno marchi ufficiali numerati; gli eventi
        # virtuali/NFL/Sport condividono invece il marchio DAZN neutro.
        numbered = re.match(r'dazn([1-4])(?:$|[^0-9])', raw_slug)
        slug = ('dazn' + numbered.group(1)) if numbered else 'ZonaDAZN'
    # Prefer an explicitly generated +1/+24 asset when present.
    exact = _poster(str(title).lower().replace(' ', '_'))
    if '+' in raw_slug:
        variant = _POSTER_DIR + raw_slug.replace('+', 'plus') + '.png'
        try:
            from platformcode import config
            variant_file = os.path.join(
                config.get_runtime_path(), 'resources', 'media', 'sport_posters',
                raw_slug.replace('+', 'plus') + '.png',
            )
            if os.path.isfile(variant_file):
                return variant
        except Exception:
            pass
    # New IPTV-only channels are bundled by slug too; don't require adding
    # every asset to the static provider poster set.
    # On Android the xbmc shim cannot always resolve ``special://`` in
    # xbmcvfs.exists(), although the asset is present in the copied runtime.
    # Check the real runtime path and return the canonical special URI used by
    # _from_item() to expose it as a file:// URI to Coil.
    try:
        from platformcode import config
        bundled_file = os.path.join(
            config.get_runtime_path(), 'resources', 'media', 'sport_posters',
            slug + '.png',
        )
        if os.path.isfile(bundled_file):
            return _poster(slug)
    except Exception:
        pass
    return remote or ''

# ── per-row cache (memory + disk) ────────────────────────────────────────────
_CACHE_TTL = 6 * 3600
_mem_cache = {'sport': {"data": None, "ts": 0}, 'sky': {"data": None, "ts": 0},
              'tv': {"data": None, "ts": 0}}
_ready_rows = set()

def mark_row_ready(row):
    _ready_rows.add(row)

def row_ready(row):
    return row in _ready_rows

# Resolved-stream cache: par -> (manifest, kid, key, expiry_epoch).
# Populated by the probe (_sky_channel_valid already fetches a fully valid
# manifest+key), reused by resolve_sky at click-time so playing a channel needs
# NO second backend round-trip — the heroku dyno call that times out when cold.
_stream_cache = {}
_stream_cache_lock = threading.Lock()

# Set on home shutdown so a running probe abandons its wait immediately instead
# of making Kodi block on it ("script didn't stop in 5 seconds" → Back/exit
# freeze).  Cleared by reset_state() at the start of each session.
_abort_event = threading.Event()


def abort_probes():
    """Tell any running probe to stop waiting (called on home shutdown)."""
    _abort_event.set()

# Minimum remaining life a Sky manifest token must have to count as "online".
# Healthy channels carry multi-hour tokens; dead/stale ones expire within
# seconds, so a few minutes' margin cleanly separates them.
_MANIFEST_MIN_TTL = 300  # seconds (5 min)

# Ground-truth deny-list: par -> epoch until which the channel is hidden.
# Probe-level HTTP checks can't predict whether ISA will actually play a stream
# (e.g. Sky Sport Tennis's freeshot m3u8 returns #EXTM3U to python but ISA fails
# to open it).  So when a channel genuinely fails to start playing, we mark it
# dead and skip it in the probe for a while — the only reliable signal.
_DEAD_TTL = 1800  # 30 min
_dead_until = {}
_dead_lock = threading.Lock()
_dead_loaded = False


def _dead_file():
    try:
        return os.path.join(config.get_data_path(), "sportchannels_dead.json")
    except Exception:
        return None


def _load_dead():
    global _dead_loaded
    if _dead_loaded:
        return
    _dead_loaded = True
    f = _dead_file()
    if not f or not os.path.isfile(f):
        return
    try:
        with open(f, 'r') as fh:
            blob = json.load(fh)
        now = time.time()
        with _dead_lock:
            _dead_until.update({p: t for p, t in blob.items() if t > now})
    except Exception:
        pass


def _save_dead():
    f = _dead_file()
    if not f:
        return
    try:
        with _dead_lock:
            snapshot = dict(_dead_until)
        with open(f, 'w') as fh:
            json.dump(snapshot, fh)
    except Exception:
        pass


def mark_dead(par, ttl=_DEAD_TTL):
    """Hide a channel that genuinely failed to play, for *ttl* seconds."""
    if not par:
        return
    _load_dead()
    with _dead_lock:
        _dead_until[par] = time.time() + ttl
    _save_dead()
    logger.info('[Sport] mark_dead %s for %ds (playback failed)' % (par, ttl))


def _is_dead(par):
    """True if *par* is on the deny-list and the TTL hasn't elapsed."""
    _load_dead()
    with _dead_lock:
        until = _dead_until.get(par, 0)
        if until and time.time() < until:
            return True
        if until:
            _dead_until.pop(par, None)  # expired → allow re-probe
    return False


def _iptv_device_key(title):
    from platformcode.live_channel_name import channel_key
    key = channel_key(title)
    return 'device_iptv:' + key if key else ''


def hide_failed_iptv(title):
    """Local playback verdict, not a global outage or a provider rule."""
    key = _iptv_device_key(title)
    if key:
        mark_dead(key, ttl=300)


def iptv_hidden_on_device(title):
    return _is_dead(_iptv_device_key(title))


# ── adaptive resolver preference (self-healing) ──────────────────────────────
# A par here means "this channel's primary (sky@@/freeshot) failed to PLAY but
# its DaddyLive feed worked", so future plays go DaddyLive FIRST (no black-screen
# wait).  Set/cleared by the play worker on real playback outcomes; persisted so
# the learning survives restarts.  Sky Cinema (ClearKey key-rotation) and Zona
# DAZN (DNS-blocked freeshot CDN) end up here automatically.
_prefer_daddy = set()
_prefer_lock = threading.Lock()
_prefer_loaded = False

# Only channels whose PRIMARY can NEVER work go DaddyLive-first: Zona DAZN's
# freeshot CDN is DNS-blocked.  Sky Cinema is deliberately NOT seeded — its NowTV
# ClearKey primary (2-hour sessions) must be preferred whenever it's online, so it
# is tried first on every play and only falls back to DaddyLive when it fails
# (the robust fast fallback makes that cheap).  unprefer_daddy still clears a stale
# pin when a primary plays again; nothing auto-pins daddy anymore.
_PREFER_DADDY_DEFAULT = {
    "ZonaDAZN",
}


def _prefer_file():
    try:
        return os.path.join(config.get_data_path(), "sport_prefer_daddy.json")
    except Exception:
        return None


def _load_prefer():
    global _prefer_loaded
    if _prefer_loaded:
        return
    _prefer_loaded = True
    f = _prefer_file()
    if not f or not os.path.isfile(f):
        # First run: seed the known chronically-broken primaries so they play
        # via DaddyLive from the first click.
        with _prefer_lock:
            _prefer_daddy.update(_PREFER_DADDY_DEFAULT)
        _save_prefer()
        return
    try:
        with open(f, 'r') as fh:
            with _prefer_lock:
                _prefer_daddy.update(json.load(fh) or [])
    except Exception:
        pass


def _save_prefer():
    f = _prefer_file()
    if not f:
        return
    try:
        with _prefer_lock:
            snap = sorted(_prefer_daddy)
        with open(f, 'w') as fh:
            json.dump(snap, fh)
    except Exception:
        pass


def is_prefer_daddy(par):
    """True if *par* should resolve via DaddyLive first (its primary failed before)."""
    if not par:
        return False
    _load_prefer()
    with _prefer_lock:
        return par in _prefer_daddy


def prefer_daddy(par):
    """Remember that *par* plays via DaddyLive (its primary failed at play time)."""
    if not par:
        return
    _load_prefer()
    with _prefer_lock:
        if par in _prefer_daddy:
            return
        _prefer_daddy.add(par)
    _save_prefer()
    logger.info('[Sport] prefer DaddyLive for %s (primary failed at play)' % par)


def unprefer_daddy(par):
    """Clear the DaddyLive preference for *par* (its primary plays again)."""
    if not par:
        return
    _load_prefer()
    with _prefer_lock:
        if par not in _prefer_daddy:
            return
        _prefer_daddy.discard(par)
    _save_prefer()
    logger.info('[Sport] cleared DaddyLive preference for %s (primary works)' % par)


# ── ffmpegdirect preference ──────────────────────────────────────────────────
# A par here means "this channel's DaddyLive feed needs inputstream.ffmpegdirect
# rather than inputstream.adaptive" — some muxed-TS streams (Zona DAZN) make ISA
# fail with 'Codec id 27 require extradata' (video disabled, audio-only black),
# while ffmpeg's full demuxer plays them.  Self-correcting like _prefer_daddy.
_prefer_ff = set()
_prefer_ff_lock = threading.Lock()
_prefer_ff_loaded = False
_PREFER_FF_DEFAULT = {"ZonaDAZN"}


def _prefer_ff_file():
    try:
        return os.path.join(config.get_data_path(), "sport_prefer_ff.json")
    except Exception:
        return None


def _load_prefer_ff():
    global _prefer_ff_loaded
    if _prefer_ff_loaded:
        return
    _prefer_ff_loaded = True
    f = _prefer_ff_file()
    if not f or not os.path.isfile(f):
        with _prefer_ff_lock:
            _prefer_ff.update(_PREFER_FF_DEFAULT)
        _save_prefer_ff()
        return
    try:
        with open(f, 'r') as fh:
            with _prefer_ff_lock:
                _prefer_ff.update(json.load(fh) or [])
    except Exception:
        pass


def _save_prefer_ff():
    f = _prefer_ff_file()
    if not f:
        return
    try:
        with _prefer_ff_lock:
            snap = sorted(_prefer_ff)
        with open(f, 'w') as fh:
            json.dump(snap, fh)
    except Exception:
        pass


def is_prefer_ff(par):
    """True if *par*'s DaddyLive feed should use inputstream.ffmpegdirect first."""
    if not par:
        return False
    _load_prefer_ff()
    with _prefer_ff_lock:
        return par in _prefer_ff


def prefer_ff(par):
    """Remember that *par* plays via ffmpegdirect (ISA couldn't decode it)."""
    if not par:
        return
    _load_prefer_ff()
    with _prefer_ff_lock:
        if par in _prefer_ff:
            return
        _prefer_ff.add(par)
    _save_prefer_ff()
    logger.info('[Sport] prefer ffmpegdirect for %s' % par)


def unprefer_ff(par):
    """Clear the ffmpegdirect preference for *par*."""
    if not par:
        return
    _load_prefer_ff()
    with _prefer_ff_lock:
        if par not in _prefer_ff:
            return
        _prefer_ff.discard(par)
    _save_prefer_ff()


def _cache_stream(par, manifest, kid, key):
    """Store a validated (manifest, kid, key) for reuse at play-time."""
    e = re.search(r'_e~(\d+)', manifest or '')
    expiry = int(e.group(1)) if e else (time.time() + 3600)
    with _stream_cache_lock:
        _stream_cache[par] = (manifest, kid, key, expiry)


def _get_cached_stream(par):
    """Return a still-valid cached (manifest, kid, key) for *par*, or None."""
    with _stream_cache_lock:
        entry = _stream_cache.get(par)
    if not entry:
        return None
    manifest, kid, key, expiry = entry
    if expiry <= time.time() + 30:   # 30 s margin against mid-stream expiry
        with _stream_cache_lock:
            _stream_cache.pop(par, None)
        return None
    return manifest, kid, key


def _cache_file(row):
    try:
        return os.path.join(config.get_data_path(), "sportchannels_%s.json" % row)
    except Exception:
        return None


# ── HTTP helpers ─────────────────────────────────────────────────────────────
def _device_id():
    return ''.join(random.choice(string.ascii_letters + string.digits) for _ in range(6))


def _mandra_ua():
    return "MandraKodi2@@%s@@@@%s" % (_MANDRA_VERSION, _device_id())


def _urlopen_lax(req, timeout=15):
    """urlopen che RITENTA senza verifica del certificato se le CA di SISTEMA
    non bastano.

    I box Android datati hanno un trust store vecchio e falliscono con
    CERTIFICATE_VERIFY_FAILED sulle catene recenti. Sulla box di test questo
    rendeva offline TUTTI i canali daddy (e diversi SKY), mentre il resto
    dell'addon funzionava: le altre richieste passano da httptools/requests,
    che usa il bundle certifi IMPACCHETTATO NELL'ADDON invece delle CA di
    sistema. Qui si scaricano manifest pubblici: non c'e' nulla da proteggere.
    """
    try:
        return urlopen(req, timeout=timeout)
    except Exception as exc:
        if 'CERTIFICATE_VERIFY_FAILED' not in str(exc):
            raise
        import ssl
        logger.info('[Sport] CA di sistema obsolete: ritento senza verifica (%s)'
                    % getattr(req, 'full_url', '')[:80])
        return urlopen(req, timeout=timeout, context=ssl._create_unverified_context())


def _http_get(url, headers=None, timeout=15, quiet=False):
    try:
        resp = _urlopen_lax(Request(url, headers=headers or {}), timeout=timeout)
        try:
            data = resp.read()
        finally:
            resp.close()
        if isinstance(data, bytes):
            data = data.decode('utf-8', 'replace')
        return data
    except Exception as exc:
        message = '[Sport] http_get %s: %s' % (url, str(exc))
        # Offline sources are an expected probe result. Keep the detail in
        # debug without emitting ERROR I/O for every candidate on low-power
        # devices. Real playback resolution keeps quiet=False.
        (logger.debug if quiet else logger.error)(message)
        return None


def _doh_get(url, headers=None, timeout=15):
    """GET via PrippiStream's DoH resolver (bypasses Piracy-Shield DNS blocks).
    Used for dlhd.pk (daddyCode).  Returns text or None."""
    try:
        from lib import requests as _requests
        from core import resolverdns
        domain = urlparse(url).netloc
        sess = _requests.session()
        sess.mount('https://', resolverdns.CipherSuiteAdapter(domain=domain, override_dns=True))
        r = sess.get(url, headers=headers or {}, timeout=timeout, verify=False)
        return r.text
    except Exception as exc:
        logger.error('[Sport] doh_get %s: %s' % (url, str(exc)))
        return None


_cf_scraper = None
_cf_lock = threading.Lock()


def _cf_get(url, headers=None, timeout=10, quiet=False):
    """GET for freeshot CDNs (popcdn.day / lovetier.bz).

    Strategy:
    1. Try lib.requests with verify=False — handles Kodi Python 3.8 SSL cipher
       issues (SSLV3_ALERT_HANDSHAKE_FAILURE) without cloudscraper overhead.
    2. ONLY if that returns HTTP 403 (a real Cloudflare JS challenge) retry with
       cloudscraper.  On a connection timeout the host is simply unreachable —
       cloudscraper hits the SAME host, so retrying just doubles the wait (this
       is what made a dead popcdn.day block the player for 30 s); bail instead.
    Returns response text (200 only) or None."""
    hdrs = headers or {}
    cf_challenge = False
    try:
        from lib import requests as _req
        r = _req.get(url, headers=hdrs, timeout=timeout, verify=False)
        if r.status_code == 200:
            return r.text
        if r.status_code == 403:
            logger.info('[Sport] cf_get %s: HTTP 403, retrying with cloudscraper' % url)
            cf_challenge = True
        else:
            (logger.debug if quiet else logger.error)(
                '[Sport] cf_get %s: HTTP %s' % (url, r.status_code))
            return None
    except Exception as exc:
        # Connection error / timeout → host unreachable; don't double the wait.
        (logger.debug if quiet else logger.error)(
            '[Sport] cf_get %s (requests): %s' % (url, str(exc)))
        return None
    if not cf_challenge:
        return None
    global _cf_scraper
    try:
        with _cf_lock:
            if _cf_scraper is None:
                logger.info('[Sport] cf_get: initialising cloudscraper')
                from lib import cloudscraper
                _cf_scraper = cloudscraper.create_scraper()
        r = _cf_scraper.get(url, headers=hdrs, timeout=timeout)
        if r.status_code != 200:
            (logger.debug if quiet else logger.error)(
                '[Sport] cf_get %s (cloudscraper): HTTP %s' % (url, r.status_code))
            return None
        return r.text
    except Exception as exc:
        (logger.debug if quiet else logger.error)(
            '[Sport] cf_get %s (cloudscraper): %s' % (url, str(exc)))
        return None


def _backend_get(num_test, extra=''):
    url = "%s?numTest=%s%s" % (_BACKEND, num_test, extra)
    # 12 s, not 20: the keepalive keeps the dyno warm so it answers in ~1-2 s; a
    # shorter cap means a probe thread can't hang for 20 s and block Back/exit.
    return _http_get(url, headers={'User-Agent': _mandra_ua()}, timeout=12)


def _xor_decrypt(data_b64, key=_XOR_SECRET):
    import base64
    raw = base64.b64decode(data_b64)
    kb = key.encode('utf-8')
    out = bytearray(len(raw))
    for i in range(len(raw)):
        out[i] = raw[i] ^ kb[i % len(kb)]
    return out.decode('utf-8', 'replace')


def _strip_color(s):
    return re.sub(r'\[/?COLOR[^\]]*\]', '', s or '').strip()


# ── channel-list refresh (background) ────────────────────────────────────────
def _parse_sport_backend():
    """Rebuild the Sport list from the live backend (A1A165 + A1A165A)."""
    raw_sky = _backend_get(_CODE_SPORT_SKY)
    try:
        sky_items = json.loads(raw_sky or '{}').get('items') or []
    except (ValueError, AttributeError):
        sky_items = []

    fs_map = {}
    fs_channels = {}
    dazn = None
    dazn_mh = None
    raw_sky2 = _backend_get(_CODE_SPORT_SKY2)
    if raw_sky2:
        try:
            for it in json.loads(raw_sky2).get('items', []):
                mr = it.get('myresolve', '') or ''
                if (mr.startswith('mediahosting@@') and re.fullmatch(
                        r'DAZN\s*\[MH\]', _strip_color(it.get('title', '')), re.I)):
                    code = mr.split('@@', 1)[1]
                    if re.fullmatch(r'[0-9]{1,6}', code):
                        dazn_mh = {'title': 'DAZN', 'kind': 'mediahosting',
                                   'par': 'dazn_mh', 'source_code': code, 'fs': None,
                                   'logo': _logo_for('ZonaDAZN', it.get('thumbnail', ''))}
                    continue
                if mr.startswith('freeshot@@'):
                    code = mr.split('@@', 1)[1]
                    if not re.fullmatch(r'[A-Za-z0-9_-]{1,64}', code):
                        continue
                    if code == 'ZonaDAZN':
                        dazn = {"title": u"Zona DAZN", "kind": "freeshot",
                                "par": "ZonaDAZN", "fs": None,
                                "logo": _logo_for("ZonaDAZN", it.get('thumbnail', ''))}
                        continue
                    norm = code.lower()
                    if norm.endswith('it'):
                        norm = norm[:-2]
                    fs_map[norm] = code
                    title = re.sub(r'\s*\[FS\]\s*$', '', _strip_color(it.get('title', '')), flags=re.I)
                    fs_channels[norm] = {'title': title or code, 'kind': 'freeshot',
                                         'par': norm, 'fs': code,
                                         'logo': _logo_for(norm, it.get('thumbnail', ''))}
        except Exception:
            pass

    channels = [dazn_mh] if dazn_mh else []
    primary_codes = set()
    for it in sky_items:
        mr = it.get('myresolve', '') or ''
        if not mr.startswith('sky@@'):
            continue
        par = mr.split('@@', 1)[1]
        primary_codes.add(par.lower())
        channels.append({
            "title": _strip_color(it.get('info') or it.get('title') or par),
            "kind": "sky", "par": par, "fs": fs_map.get(par.lower()),
            "logo": _logo_for(par, it.get('thumbnail', '')),
        })
    channels.extend(ch for code, ch in fs_channels.items() if code not in primary_codes)
    if dazn:
        channels.append(dazn)
    if not channels:
        return None
    # New DaddyLive sport channels with no sky@@ equivalent (Eurosport, Rai Sport).
    channels.extend(_daddy_channels('sport'))

    # Probe all channels in parallel; keep only the online ones.  No fallback to
    # the full list: if nothing is online the row stays empty (titled but empty)
    # rather than showing channels that won't play.
    online = _probe_parallel(channels)
    logger.info('[Sport] sport online: %d/%d channels' % (len(online), len(channels)))
    return online


def _hls_playable(url, headers, timeout=6):
    """True se l'HLS è DAVVERO riproducibile adesso, non solo un file #EXTM3U.

    Il probe precedente si fermava a '#EXTM3U nei primi 64 byte': un master
    playlist o una CDN che serve il manifest ma nega i segmenti (403) passava il
    check e poi falliva in ISA ('error opening .../index.m3u8'). Qui:
      - scarica il manifest (intero, è piccolo);
      - se è un MASTER (#EXT-X-STREAM-INF) risolve la prima variante e verifica
        che risponda con un altro #EXTM3U;
      - poi, sulla media playlist, estrae il PRIMO segmento e ne verifica la
        raggiungibilità reale (status 200) con un GET di pochi byte.
    Un canale morto (segmenti 403 / CDN vuota) viene così escluso dalla home."""
    try:
        body = _http_get(url, headers=headers, timeout=timeout, quiet=True)
    except Exception:
        body = None
    if not body or '#EXTM3U' not in body:
        return False
    base = url.rsplit('/', 1)[0] + '/'

    def _abs(u):
        u = u.strip()
        if u.startswith('http'):
            return u
        if u.startswith('/'):
            m = re.match(r'(https?://[^/]+)', url)
            return (m.group(1) if m else base.rstrip('/')) + u
        return base + u

    # Master playlist → scendi di un livello alla prima variante.
    if '#EXT-X-STREAM-INF' in body:
        var = None
        for line in body.splitlines():
            line = line.strip()
            if line and not line.startswith('#'):
                var = _abs(line)
                break
        if not var:
            return False
        try:
            sub = _http_get(var, headers=headers, timeout=timeout, quiet=True)
        except Exception:
            sub = None
        if not sub or '#EXTM3U' not in sub:
            return False
        body, base = sub, var.rsplit('/', 1)[0] + '/'

    # Media playlist → verifica che il primo segmento risponda davvero.
    seg = None
    for line in body.splitlines():
        line = line.strip()
        if line and not line.startswith('#'):
            seg = _abs(line)
            break
    if not seg:
        # nessun segmento elencato (playlist vuota) = non riproducibile
        return False
    try:
        h = dict(headers or {})
        h['Range'] = 'bytes=0-1'
        resp = _urlopen_lax(Request(seg, headers=h), timeout=timeout)
        code = resp.getcode()
        resp.read(2)
        resp.close()
        return code in (200, 206)
    except Exception as exc:
        logger.debug('[Sport] hls_playable segment fail %s: %s' % (seg[:80], exc))
        return False


def _sky_channel_valid(par):
    """True if a sky@@ channel is currently playable: the backend returns a
    non-expired manifest whose default_KID matches the ClearKey it provides.
    This is exactly what decides whether inputstream.adaptive can decrypt it."""
    raw = _backend_get(_CODE_SKY_RESOLVE, "&id=" + par)
    if not raw:
        logger.debug('[Sport] sky_valid %s: backend no response' % par)
        return False
    try:
        obj = json.loads(_xor_decrypt(json.loads(raw).get('data')))
        man = obj['manifest']
        bkid = (obj.get('kid') or '').replace('-', '').lower()
        if not bkid:
            logger.debug('[Sport] sky_valid %s: no kid in backend response' % par)
            return False
        # Reject manifests that are expired OR about to expire: healthy channels
        # carry tokens valid for HOURS, while dead ones (e.g. Sky Sport Tennis
        # when not actively restreamed) get a stale token with seconds of life
        # that the backend never refreshes.  Requiring a comfortable margin keeps
        # those off the carousel entirely instead of letting them fail on click.
        e = re.search(r'_e~(\d+)', man)
        if e and int(e.group(1)) < time.time() + _MANIFEST_MIN_TTL:
            logger.debug('[Sport] sky_valid %s: manifest token expired/expiring (ts=%s, now=%d)'
                         % (par, e.group(1), int(time.time())))
            return False  # expired/near-expiry → dead by click time, segments 403
        mpd = _http_get(man, headers={'User-Agent': _NOWTV_UA,
                                      'Referer': _NOWTV_HOST + '/'}, timeout=6,
                        quiet=True)
        if not mpd:
            logger.debug('[Sport] sky_valid %s: CDN MPD unreachable' % par)
            return False
        m = re.search(r'default_KID="([^"]+)"', mpd)
        if not m:
            logger.debug('[Sport] sky_valid %s: no default_KID in MPD' % par)
            return False
        match = m.group(1).replace('-', '').lower() == bkid
        if not match:
            logger.debug('[Sport] sky_valid %s: KID mismatch (mpd=%s backend=%s)' % (
                par, m.group(1).replace('-', '').lower(), bkid))
        elif obj.get('key'):
            # Stream is fully valid right now — cache it so clicking the channel
            # replays it directly with no second (timeout-prone) backend call.
            _cache_stream(par, man, obj['kid'], obj['key'])
        return match
    except Exception as exc:
        logger.debug('[Sport] sky_valid %s: exception %s' % (par, exc))
        return False


def _freeshot_ok(code):
    """True only if the freeshot stream actually delivers a manifest right now.

    A token alone is NOT enough: the lovetier.bz CDN routinely hands out a valid
    token while serving no segments, so ISA opens the m3u8, stalls and fails on
    click (curl timeout 28).  We therefore resolve the full URL and verify the CDN
    returns a real HLS manifest (#EXTM3U) within a short timeout — dead channels
    stay off the row instead of showing as online and failing on click.  Costs one
    extra round-trip per channel, but the probe runs all channels in parallel."""
    url = resolve_freeshot(code, quiet=True)
    if not url:
        logger.debug('[Sport] freeshot_ok %s: no token/url' % code)
        return False
    ok = _hls_playable(url, {'User-Agent': _NOWTV_UA, 'Referer': _FREESHOT_REFERER}, timeout=6)
    logger.debug('[Sport] freeshot_ok %s: %s' % (code, 'OK' if ok else 'not playable'))
    return ok


def _iptvorg_ok(display_name):
    """True if the iptv-org channel resolves to a stream that actually responds.
    Without this an entry stays in the row even when its upstream URL is dead
    (e.g. FIFA+), so clicking it just fails."""
    url = resolve_iptvorg(display_name, quiet=True)
    if not url:
        logger.debug('[Sport] iptvorg_ok %s: not found in iptv-org list' % display_name)
        return False
    ok = _hls_playable(url, {'User-Agent': _NOWTV_UA}, timeout=6)
    logger.debug('[Sport] iptvorg_ok %s: %s' % (display_name, 'OK' if ok else 'not playable'))
    return ok


def _channel_token_valid(ch):
    """Online probe deciding whether a channel actually plays right now.

    Mirrors resolve_listitem()'s order: a sky channel is online if its ClearKey
    stream is fully valid (non-expired manifest whose KID matches the key — see
    _sky_channel_valid), OR its freeshot fallback has a live token.  Pure
    freeshot channels are online iff the freeshot token is live; iptv-org is
    online iff its upstream m3u8 actually responds."""
    kind = ch.get('kind', '')
    par  = ch.get('par', '')
    fs   = ch.get('fs')
    ch.pop('_validated_route', None)
    ch.pop('_validated_code', None)

    # Ground truth wins over any HTTP check: a channel that just failed to play
    # in ISA stays hidden until its deny-list TTL elapses.
    if _is_dead(par):
        logger.debug('[Sport] %s: deny-listed (recent playback failure)' % par)
        return False

    if kind == 'mediahosting':
        from platformcode import mediahosting
        code = ch.get('source_code') or ''
        ok = mediahosting.online(code)
        if ok:
            ch['_validated_route'] = 'mediahosting'
            ch['_validated_code'] = code
        return ok

    if kind == 'iptvorg':
        ok = _iptvorg_ok(par)
        if ok:
            ch['_validated_route'] = 'primary'
        return ok

    # DaddyLive standalone channel: online iff it resolves to a live manifest.
    if kind == 'daddy':
        ok = _daddy_ok(par)
        if ok:
            ch['_validated_route'] = 'daddy'
            ch['_validated_code'] = par
        return ok

    # Sky ClearKey: full check (expiry gates the MPD fetch, so expired channels
    # cost only the resolve call — no wasted CDN round-trip).
    if kind == 'sky' and _sky_channel_valid(par):
        ch['_validated_route'] = 'sky'
        return True

    # Freeshot: fallback for sky channels, or the channel's own resolver.
    fs_code = fs if fs else (par if kind == 'freeshot' else None)
    if fs_code and _freeshot_ok(fs_code):
        ch['_validated_route'] = 'freeshot'
        ch['_validated_code'] = fs_code
        return True

    # Last resort: the channel's DaddyLive Italian feed (fallback only, so a
    # channel whose sky@@/freeshot are down still shows if daddy is live).
    dcode = _DADDY_FALLBACK.get(par)
    if dcode and _daddy_ok(dcode):
        ch['_validated_route'] = 'daddy'
        ch['_validated_code'] = dcode
        return True

    return False


def _probe_parallel(channels, timeout=25):
    """Probe all channels in parallel; return only the online ones.
    Channels still running after *timeout* WALL-CLOCK seconds get excluded."""
    if not channels:
        return []
    abort = _abort_event  # retain this session's stop even when Home is reopened
    # Four workers need a wider wall-clock window to cover the full list. The
    # work is deferred until after paint, so duration is preferable to spawning
    # one thread per channel and starving the UI.
    if deviceprofile.is_low_power():
        timeout = max(timeout, 90)
    results = {}
    t0 = time.time()
    logger.info('[Sport] probe_parallel: starting %d channels (timeout=%ds)' % (len(channels), timeout))

    try:
        import queue
    except ImportError:
        import Queue as queue
    jobs = queue.Queue()
    for channel in channels:
        jobs.put(channel)
    deadline = t0 + timeout

    def _probe_worker():
        while time.time() < deadline and not abort.is_set():
            try:
                ch = jobs.get_nowait()
            except queue.Empty:
                return
            par = ch.get('par', '')
            try:
                ok = _channel_token_valid(ch)
                results[par] = ok
                logger.debug('[Sport] probe %s [%s]: %s' % (
                    par, ch.get('kind', '?'), 'ONLINE' if ok else 'offline'))
            except Exception as exc:
                results[par] = False
                logger.debug('[Sport] probe %s: exception %s' % (par, exc))
            finally:
                jobs.task_done()

    worker_count = min(len(channels), deviceprofile.worker_count('live_probe', 10))
    logger.info('[Sport] probe_parallel: %d bounded workers' % worker_count)
    threads = [threading.Thread(target=_probe_worker, daemon=True)
               for _ in range(worker_count)]
    for t in threads:
        t.start()
    # Wait against ONE shared deadline, polling so we can bail the instant the
    # home shuts down.  The old per-thread `join(timeout)` added up to N×timeout
    # when several channels hung (probe took 82-121 s in the wild → froze the UI
    # on Back/exit because Kodi waited on these threads).
    while time.time() < deadline:
        if abort.is_set():
            logger.info('[Sport] probe_parallel: aborted (home closing)')
            break
        if not any(t.is_alive() for t in threads):
            break
        time.sleep(0.2)

    timed_out = [ch['par'] for ch in channels if ch.get('par', '') not in results]
    if timed_out:
        logger.error('[Sport] probe_parallel: timed out (>%ds): %s' % (timeout, ', '.join(timed_out)))

    online = [ch for ch in channels if results.get(ch.get('par', ''), False)]
    logger.info('[Sport] probe_parallel: done in %.1fs — %d/%d online' % (
        time.time() - t0, len(online), len(channels)))
    return online


def _parse_sky_backend():
    """Rebuild the SKY list.  Sky Cinema channels that are currently playable go
    FIRST, then LIVE SKY (A1A260, sky@@) which auto-updates from the backend."""
    raw = _backend_get(_CODE_LIVE_SKY)
    if not raw:
        return None
    try:
        items = json.loads(raw).get('items', [])
    except Exception:
        return None

    live = []
    for it in items:
        mr = it.get('myresolve', '') or ''
        if not mr.startswith('sky@@'):
            continue
        par = mr.split('@@', 1)[1]
        title = _TITLE_OVERRIDE.get(par) or _strip_color(it.get('info') or it.get('title') or par)
        live.append({
            "title": title,
            "kind": "sky", "par": par, "fs": None,
            "logo": _logo_for(par, it.get('thumbnail', '')),
        })
    if not live:
        return None

    # Probe ALL candidates (cinema + live + new DaddyLive sky) in parallel.
    cinema_cands = [dict(c, logo=_logo_for(c["par"])) for c in CINEMA_CANDIDATES]
    daddy_sky    = _daddy_channels('sky')   # new ones only (e.g. Sky Cinema Uno +24)
    all_cands    = cinema_cands + live + daddy_sky
    online       = _probe_parallel(all_cands)

    cinema_online = [c for c in online if c in cinema_cands]
    live_online   = [c for c in online if c in live]
    daddy_online  = [c for c in online if c in daddy_sky]
    logger.info('[Sport] sky online: %d cinema, %d live, %d daddy (of %d+%d+%d)' % (
        len(cinema_online), len(live_online), len(daddy_online),
        len(cinema_cands), len(live), len(daddy_sky)))

    # Interleave each new DaddyLive cinema channel right after its 'after' sibling
    # (e.g. Sky Cinema Uno +24 right after Sky Cinema Uno) instead of dumping them
    # at the end of the row.
    ordered_cinema = []
    used = set()
    for c in cinema_online:
        ordered_cinema.append(c)
        for d in daddy_online:
            if id(d) not in used and _DADDY.get(d['par'], {}).get('after') == c['par']:
                ordered_cinema.append(d)
                used.add(id(d))
    leftover = [d for d in daddy_online if id(d) not in used]
    return ordered_cinema + leftover + live_online


def _parse_tv_backend():
    """Dirette gratuite ufficiali Rai/Mediaset/La7/Discovery (logica S4Me)."""
    from platformcode import tvchannels
    def publish(items):
        cache = _mem_cache['tv']
        if not cache['data'] or time.time() - cache['ts'] >= _CACHE_TTL or len(items) > len(cache['data']):
            cache.update(data=_tv_cards(items), ts=time.time())

    return _tv_cards(tvchannels.load(on_update=publish))


def _tv_cards(items):
    channels = []
    for index, item in enumerate(items):
        try:
            channels.append({
                'title': item.fulltitle or item.title,
                'logo': item.thumbnail or item.fanart,
                'kind': 'provider',
                'par': 'provider@@%s@@%d' % (item.channel, index),
                'provider_item': json.loads(item.tojson()),
            })
        except Exception as exc:
            logger.error('[TV] serializzazione: %s' % str(exc))
    return channels


def _parse_iptv_row(row):
    """Legacy IPTV hook, deliberately inert in public Live releases."""
    if not IPTV_LIVE_ENABLED:
        return []
    try:
        from platformcode import iptv_pool
        category = row.replace('iptv_', '', 1)
        out = []
        seen = set()
        for item in iptv_pool.channels(category):
            title = item.get('title') or ''
            if not title:
                continue
            if title.casefold().strip() == 'netflix live':
                continue
            # Peter Pan pubblica spesso la stessa voce due volte e una seconda
            # variante "(Buffering)". Mostrare entrambe rallenta la riga e crea
            # decine di tessere senza logo: conserviamo una sola voce canonica,
            # preferendo naturalmente quella normale che arriva per prima.
            canonical = re.sub(r'\s*\((?:buffering)\)\s*', ' ', title,
                               flags=re.I)
            canonical = re.sub(r'\s+', ' ', canonical).casefold().strip()
            if canonical in seen:
                continue
            seen.add(canonical)
            from platformcode import iptv_pool
            local_logo = _iptv_logo(title, item.get('logo', ''))
            if not local_logo:
                local_logo = iptv_pool.logo_for(title, item.get('logo', ''))
            out.append({'title': title, 'kind': 'iptv', 'par': title,
                        'fs': None, 'logo': local_logo,
                        'sources': item.get('sources', [])})
        return out
    except Exception as exc:
        logger.error('[Sport] IPTV %s: %s' % (row, exc))
        return []

_PARSERS = {'sport': _parse_sport_backend, 'sky': _parse_sky_backend,
            'tv': _parse_tv_backend}


def _load_disk_cache(row):
    f = _cache_file(row)
    if not f or not os.path.isfile(f):
        return None
    try:
        with open(f, 'r') as fh:
            blob = json.load(fh)
        if time.time() - blob.get('ts', 0) < _CACHE_TTL:
            return blob.get('data')
    except Exception:
        pass
    return None


def _save_disk_cache(row, data):
    f = _cache_file(row)
    if not f:
        return
    try:
        with open(f, 'w') as fh:
            json.dump({"ts": time.time(), "data": data}, fh)
    except Exception as exc:
        logger.error('[Sport] save cache %s: %s' % (row, str(exc)))


def refresh_background():
    """Refresh rows whose cache is stale; skip rows that are still fresh."""
    now = time.time()
    stale = [r for r in _PARSERS
             if (now - _mem_cache[r]['ts']) >= _CACHE_TTL]
    if not stale:
        return  # both caches fresh — nothing to do
    for row in stale:
        parser = _PARSERS[row]
        try:
            fresh = parser()
            if row == 'tv' and not fresh:
                continue
            # None = probe could not run (backend down) → keep the previous list.
            # [] = probe ran and nothing is online → persist the empty list so the
            # row correctly shows no channels (never resurrect stale offline ones).
            if fresh is not None:
                _mem_cache[row]['data'] = fresh
                _mem_cache[row]['ts'] = time.time()
                _save_disk_cache(row, fresh)
                logger.info('[Sport] %s list refreshed: %d channels' % (row, len(fresh)))
        except Exception as exc:
            logger.error('[Sport] refresh %s: %s' % (row, str(exc)))


_KEEPALIVE_INTERVAL = 50   # seconds — dyno sleeps after ~60 s of inactivity
_keepalive_running = False
_keepalive_lock = threading.Lock()


def _keepalive_loop(stop_event):
    """Ping the backend every 50 s so the Heroku dyno never goes to sleep."""
    base = _BACKEND.rsplit('/filter.php', 1)[0] + '/'
    while not stop_event.wait(timeout=_KEEPALIVE_INTERVAL):
        try:
            resp = _urlopen_lax(Request(base, headers={'User-Agent': _mandra_ua()}), timeout=10)
            resp.close()
            logger.debug('[Sport] keepalive ping OK')
        except Exception as exc:
            logger.debug('[Sport] keepalive ping: %s' % str(exc))


def start_keepalive(stop_event):
    """Start the background keep-alive thread, exactly once per session.

    onInit re-fires every time the home regains focus after playback, so guard
    against spawning duplicate keepalive threads that would hammer the backend."""
    global _keepalive_running
    with _keepalive_lock:
        if _keepalive_running:
            return
        _keepalive_running = True
    t = threading.Thread(target=_keepalive_loop, args=(stop_event,))
    t.daemon = True
    t.name = 'SportKeepalive'
    t.start()
    logger.info('[Sport] keepalive started (interval=%ds)' % _KEEPALIVE_INTERVAL)


def reset_state():
    """Re-initialise module state at the start of a new home session.

    Kodi force-kills the previous script if its background threads don't stop in
    5 s ("script didn't stop in 5 seconds - let's kill it").  Module globals then
    survive into the next session in a possibly-broken state — a lock a killed
    thread never released would deadlock every resolve/probe, so NO channel would
    play.  Rebuild the locks and clear the run-once flags for a clean slate.
    Cached data (channel lists, deny-list) is left intact — it's still valid."""
    global _stream_cache_lock, _dead_lock, _cf_lock, _keepalive_lock, _prefer_lock, _abort_event
    global _prefer_ff_lock, _keepalive_running, _cf_scraper
    _stream_cache_lock = threading.Lock()
    _dead_lock = threading.Lock()
    _cf_lock = threading.Lock()
    _keepalive_lock = threading.Lock()
    _prefer_lock = threading.Lock()
    _prefer_ff_lock = threading.Lock()
    _keepalive_running = False
    _cf_scraper = None   # a half-initialised scraper from a killed thread is unusable
    _abort_event = threading.Event()
    _ready_rows.clear()
    logger.info('[Sport] module state reset for new session')


def remove_channel(row_key, par):
    """Remove one channel (by par) from the memory and disk cache for *row_key*.

    Does NOT deny-list — a resolve failure can be transient (cold backend, a CDN
    blip, the network hiccup right after a force-kill), so the next probe should
    be free to bring the channel back.  Only a genuine ISA playback failure
    deny-lists, via an explicit mark_dead() from the play worker."""
    mc = _mem_cache.get(row_key)
    if mc and mc['data'] is not None:
        before = len(mc['data'])
        mc['data'] = [ch for ch in mc['data'] if ch.get('par') != par]
        if len(mc['data']) < before:
            _save_disk_cache(row_key, mc['data'])
            logger.info('[Sport] remove_channel %s from %s → %d remaining'
                        % (par, row_key, len(mc['data'])))


def get_channels(row):
    """Currently-online channel list for a row: memory → disk.

    Returns [] when there is no cached probe result yet (cold start): we never
    show the bundled default list because it isn't probe-verified and would put
    offline channels in front of the user (clicking a dead one can hard-crash the
    player).  The empty row is filled live by the home once refresh_background()
    finishes its probe."""
    mc = _mem_cache.get(row)
    if mc and mc['data'] and (time.time() - mc['ts']) < _CACHE_TTL:
        logger.debug('[Sport] get_channels %s: from memory (%d items)' % (row, len(mc['data'])))
        return mc['data']
    # La cache su disco non prova che un live sia riproducibile oggi. Ogni
    # processo parte vuoto e rivela la riga solo dopo il probe corrente.
    logger.info('[Sport] get_channels %s: cold start — no cache yet' % row)
    return []


# ── row building ─────────────────────────────────────────────────────────────
def build_items(row, cached_only=False):
    """Build the Item list for a row.  Items carry the channel poster and a
    sport_* payload used by the home's click handler to play them directly.
    infoLabels['_enr']=1 makes the home's TMDB-enrichment loops skip them."""
    items = []
    remote_rows = []
    if row in ('sky', 'sport'):
        from platformcode import live_catalog
        if not cached_only:
            live_catalog.refresh()
        remote_rows = live_catalog.online_rows(row)
        for ch in remote_rows:
            ch['logo'] = _catalog_logo(ch)
        if not row_ready(row) and not remote_rows:
            return []
    channel_rows = ([ch for ch in remote_rows if ch['kind'] != 'iptv_vm']
                    + list(get_channels(row))
                    + [ch for ch in remote_rows if ch['kind'] == 'iptv_vm'])
    if row in ('sky', 'sport'):
        channel_rows = [ch for ch in channel_rows if ch.get('_catalog_id') or live_catalog.channel_allowed(ch)]
        from platformcode.live_channel_name import channel_name
        channel_rows = [dict(ch, title=channel_name(ch.get('title')) or ch.get('title'))
                        for ch in channel_rows]
    if IPTV_LIVE_ENABLED and row == 'sky':
        for cat in ('cinema', 'intrattenimento', 'documentari'):
            channel_rows += _parse_iptv_row('iptv_' + cat)
    elif IPTV_LIVE_ENABLED and row == 'sport':
        for cat in ('sport', 'calcio'):
            channel_rows += _parse_iptv_row('iptv_' + cat)
    elif IPTV_LIVE_ENABLED and row.startswith('iptv_'):
        # Standalone IPTV rows (currently DAZN) must populate from the private
        # catalog just like the merged SKY/SPORT rows.
        channel_rows += _parse_iptv_row(row)
    # A stream that failed actual Kodi playback is more trustworthy evidence
    # than a URL/catalog entry.  This also makes the persisted 30-minute
    # deny-list effective for private IPTV entries merged into SKY/Sport.
    channel_rows = [ch for ch in channel_rows
                    if not _is_dead(ch.get('par', ''))
                    and not (ch.get('kind') == 'iptv_vm'
                             and iptv_hidden_on_device(ch.get('title')))]
    # Merge by visible title while preserving native ClearKey/Daddy priority.
    def _dedupe_key(ch):
        if ch.get('par') == 'dazn_mh':
            return 'dazn_mh'
        if row == 'sky':
            return _sky_canonical_title(ch.get('title', ''))
        if row == 'sport':
            return _sport_canonical_title(ch.get('title', ''))
        return str(ch.get('title', '')).casefold().strip()
    from platformcode.managed_live import group_rows
    channel_rows = group_rows(channel_rows,_dedupe_key)
    if row == 'sky':
        channel_rows.sort(key=_sky_sort_key)
    elif row == 'sport':
        # Dedicated MH source is first only AFTER it passed the normal live
        # probe; other channels retain their existing order and priorities.
        channel_rows.sort(key=lambda ch: 0 if ch.get('par') == 'dazn_mh' else 1)
    elif IPTV_LIVE_ENABLED and row == 'iptv_dazn':
        # I feed Champions vengono pubblicati in testa da alcune liste Peter
        # Pan; nella riga DAZN devono rimanere sempre in coda.
        channel_rows.sort(key=lambda ch: (
            1 if 'champions' in str(ch.get('title', '')).casefold() else 0,))
    for ch in channel_rows:
        try:
            if ch.get('par') == 'dazn_mh':
                ch = dict(ch, title='DAZN')
            if ch.get('kind') == 'provider' and ch.get('provider_item'):
                it = Item().fromjson(json.dumps(ch['provider_item']))
                it.is_live_channel = True
                it._app_live_provider = True
                items.append(it)
                continue
            it = Item(
                fulltitle=ch['title'], title=ch['title'],
                thumbnail=ch.get('logo', ''), fanart=ch.get('logo', ''),
                contentType='video', action='live_channel',
                infoLabels={'_enr': 1, 'mediatype': 'video', 'plot': ch['title']},
            )
            it.is_live_channel = True
            it.sport_kind = ch['kind']
            it.sport_par = ch['par']
            it.sport_fs = ch.get('fs')
            it.sport_sources = ch.get('sources', [])
            it.sport_validated_route = ch.get('_validated_route', '')
            if ch.get('kind') == 'iptv':
                it.sport_validated_route = 'primary'
            it.sport_validated_code = ch.get('_validated_code', '')
            it.sport_source_code = ch.get('source_code', '')
            it.sport_alternates = ch.get('_alternates', [])
            items.append(it)
        except Exception as exc:
            logger.error('[Sport] build_items %s: %s' % (ch.get('title'), str(exc)))
    return items


def row_label(row):
    return _ROWS[row]['label']


# ── resolvers ────────────────────────────────────────────────────────────────
def _mpd_alive(man):
    """Quick liveness check on a Sky MPD URL before handing it to ISA.

    The CDN (cssott02.com) can go down between the probe and the click; feeding
    ISA a dead manifest makes it hang ~45 s on socket timeouts and freezes the
    whole UI (the 'crash' the user saw).  A short HEAD-like GET catches it so we
    can fail fast / fall back instead."""
    try:
        resp = _urlopen_lax(Request(man, headers={'User-Agent': _NOWTV_UA,
                                                  'Referer': _NOWTV_HOST + '/'}), timeout=6)
        code = resp.getcode()
        resp.close()
        return code == 200
    except Exception as exc:
        logger.info('[Sport] mpd_alive: dead/slow CDN — %s' % str(exc))
        return False


def resolve_sky(channel_id):
    """Return (manifest, kid, key) for a SKY channel, or None.

    Rejects a manifest whose signed-URL token has already expired or whose CDN is
    unreachable: those serve nothing but 403s/timeouts and feeding one to
    inputstream.adaptive can hang/crash the player.  Caller falls back to
    freeshot (or fails gracefully) on None."""
    # Fast path: reuse the stream the probe validated — but re-check the CDN is
    # still alive, since it may have gone down since the probe.
    cached = _get_cached_stream(channel_id)
    if cached and _mpd_alive(cached[0]):
        logger.info('[Sport] resolve_sky %s: reusing probed stream (cache hit)' % channel_id)
        return cached
    if cached:
        # CDN died since the probe → drop the stale entry and re-resolve fresh.
        logger.info('[Sport] resolve_sky %s: cached CDN dead, re-resolving' % channel_id)
        with _stream_cache_lock:
            _stream_cache.pop(channel_id, None)
    raw = _backend_get(_CODE_SKY_RESOLVE, "&id=" + channel_id)
    if not raw:
        return None
    try:
        data = json.loads(_xor_decrypt(json.loads(raw).get('data')))
        man = data['manifest']
        e = re.search(r'_e~(\d+)', man)
        if e and int(e.group(1)) < time.time():
            logger.info('[Sport] resolve_sky %s: manifest token expired' % channel_id)
            return None
        if not _mpd_alive(man):
            logger.info('[Sport] resolve_sky %s: CDN unreachable' % channel_id)
            return None
        if data.get('key'):
            _cache_stream(channel_id, man, data['kid'], data['key'])
        return man, data['kid'], data['key']
    except Exception as exc:
        logger.error('[Sport] resolve_sky %s: %s' % (channel_id, str(exc)))
        return None


def resolve_freeshot(code, quiet=False):
    """Resolve a SKY 2 channel with a fresh grant from its current player."""
    if not re.fullmatch(r'[A-Za-z0-9_-]{1,64}', str(code or '')):
        return None
    from platformcode import live_profiles
    remote=live_profiles.profile('freeshot')
    if remote:
        page=_http_get(live_profiles.address(remote['player'],code),headers=live_profiles.headers(remote),timeout=8,quiet=quiet)
        token=re.search(r'currentToken:\s*"([^"\r\n]+)"',page or '')
        return live_profiles.address(remote['stream'],code,token[1]) if token else None
    headers = {'User-Agent': _NOWTV_UA, 'Referer': _FREESHOT_REFERER}
    try:
        with urlopen(Request('https://wideiptv.top/player/' + code,
                             headers=headers), timeout=8) as response:
            page = response.read(256 * 1024).decode('utf-8', 'replace')
    except (OSError, ValueError) as exc:
        (logger.debug if quiet else logger.error)(
            '[Sport] resolve_freeshot %s: player unavailable (%s)' % (code, type(exc).__name__))
        return None
    m = re.search(r'currentToken:\s*"([^"\r\n]+)"', page)
    if not m:
        (logger.debug if quiet else logger.error)(
            '[Sport] resolve_freeshot %s: no token' % code)
        return None
    return 'https://cdn.hdm1.net/%s/tracks-v1a1/mono.m3u8?%s' % (
        code, urlencode({'token': m.group(1)}))


def resolve_daddycode(code):
    """Resolve a dlhd.pk daddyCode channel to an HLS m3u8.  Routed through DoH
    to bypass the Piracy-Shield DNS block.  Returns (url, referer) or None."""
    hdr = {'User-Agent': _NOWTV_UA, 'Referer': 'https://dlhd.pk/', 'Accept': '*/*'}
    page1 = _doh_get("https://dlhd.pk/stream/stream-%s.php" % code, headers=hdr, timeout=15)
    if not page1:
        return None
    m = re.search(r'<iframe src="(.*?)"', page1)
    if not m:
        logger.error('[Sport] daddycode %s: no iframe' % code)
        return None
    iframe = m.group(1)
    ref = '%s://%s/' % (urlparse(iframe).scheme, urlparse(iframe).netloc)
    page2 = _doh_get(iframe, headers={'User-Agent': _NOWTV_UA, 'Referer': 'https://dlhd.pk/'}, timeout=15)
    if not page2:
        return None
    m2 = re.search(r"window\.atob\('(.*?)'\)", page2)
    if not m2:
        logger.error('[Sport] daddycode %s: no atob' % code)
        return None
    import base64
    try:
        link = base64.b64decode(m2.group(1)).decode('utf-8')
    except Exception:
        return None
    return link, ref


# ── DaddyLive Italia (kind='daddy') ──────────────────────────────────────────
# A single source (backend A1A124, the same Heroku backend used for SKY/Sport)
# covers TheGroove360 "SKY SPORT+DAZN" / "DADDYLIVE ITALIAN" and MandraKodi
# "ITA DADDY" — they are the same DaddyLive Italian lineup.
#
# Resolve scheme (current, verified): stream-<id>.php → player <iframe> →
# window.atob('<base64>') = signed HLS m3u8.  The front domain rotates, so we
# discover it by following dlhd.pk's redirect.  System DNS resolves the CDNs on
# this network; _doh_get is kept as a fallback for Piracy-Shield-blocked setups.
#
# _DADDY maps each premium id → display name, target row, and (if it duplicates
# a channel we already serve via sky@@) the existing 'par' it acts as a FALLBACK
# for.  alias!=None ⇒ used only as fallback (no duplicate tile).  alias==None ⇒
# a NEW channel shown in its row (online-only).  866/876 (US/UK) are excluded.
_DADDY = {
    # SPORT — fallback for existing sky@@ channels (no duplicate tiles)
    "869": {"name": u"Sky Sport 24",      "row": "sport", "alias": "skysport24"},
    "461": {"name": u"Sky Sport Uno",     "row": "sport", "alias": "skysportuno"},
    "870": {"name": u"Sky Sport Calcio",  "row": "sport", "alias": "skysportcalcio"},
    "462": {"name": u"Sky Sport Arena",   "row": "sport", "alias": "skysportarena"},
    "460": {"name": u"Sky Sport Max",     "row": "sport", "alias": "skysportmax"},
    "576": {"name": u"Sky Sport Tennis",  "row": "sport", "alias": "skysporttennis"},
    "577": {"name": u"Sky Sport F1",      "row": "sport", "alias": "skysportf1"},
    "575": {"name": u"Sky Sport MotoGP",  "row": "sport", "alias": "skysportmotogp"},
    "875": {"name": u"Sky Sport Basket",  "row": "sport", "alias": "skysportbasket"},
    "574": {"name": u"Sky Sport Golf",    "row": "sport", "alias": "skysportgolf"},
    "871": {"name": u"Sky Sport 251",     "row": "sport", "alias": "skysport251"},
    "872": {"name": u"Sky Sport 252",     "row": "sport", "alias": "skysport252"},
    "873": {"name": u"Sky Sport 253",     "row": "sport", "alias": "skysport253"},
    "874": {"name": u"Sky Sport 254",     "row": "sport", "alias": "skysport254"},
    "877": {"name": u"Zona DAZN",         "row": "sport", "alias": "ZonaDAZN"},
    # SPORT — new (no existing equivalent)
    "878": {"name": u"Eurosport 1",       "row": "sport", "alias": None},
    "879": {"name": u"Eurosport 2",       "row": "sport", "alias": None},
    "882": {"name": u"Rai Sport",         "row": "sport", "alias": None},
    # SKY — fallback for existing entertainment/cinema
    "881": {"name": u"Sky Uno",               "row": "sky", "alias": "skyuno"},
    "880": {"name": u"Sky Serie",             "row": "sky", "alias": "skyserie"},
    "860": {"name": u"Sky Cinema Uno",        "row": "sky", "alias": "skycinemauno"},
    "861": {"name": u"Sky Cinema Action",     "row": "sky", "alias": "skycinemaaction"},
    "859": {"name": u"Sky Cinema Collection", "row": "sky", "alias": "skycinemacollection"},
    "862": {"name": u"Sky Cinema Comedy",     "row": "sky", "alias": "skycinemacomedy"},
    "867": {"name": u"Sky Cinema Drama",      "row": "sky", "alias": "skycinemadrama"},
    "865": {"name": u"Sky Cinema Family",     "row": "sky", "alias": "skycinemafamily"},
    "864": {"name": u"Sky Cinema Romance",    "row": "sky", "alias": "skycinemaromance"},
    "868": {"name": u"Sky Cinema Suspense",   "row": "sky", "alias": "skycinemasuspense"},
    # SKY — new (placed right after its 'after' sibling in the row)
    "863": {"name": u"Sky Cinema Uno +24",    "row": "sky", "alias": None, "after": "skycinemauno"},
    # TV — new free-to-air generalisti.  Row order follows this insertion order:
    # Rai channels first, then Canale 5, Italia 1, 20 Mediaset, La7.
    "850": {"name": u"Rai 1",       "row": "tv", "alias": None},
    "851": {"name": u"Rai 2",       "row": "tv", "alias": None},
    "852": {"name": u"Rai 3",       "row": "tv", "alias": None},
    "853": {"name": u"Rai 4",       "row": "tv", "alias": None},
    "858": {"name": u"Rai Premium", "row": "tv", "alias": None},
    # DaddyLive labels id 856 "la7d" but the stream is actually Canale 5.
    "856": {"name": u"Canale 5",    "row": "tv", "alias": None},
    "854": {"name": u"Italia 1",    "row": "tv", "alias": None},
    "857": {"name": u"20 Mediaset", "row": "tv", "alias": None},
    "855": {"name": u"La7",         "row": "tv", "alias": None},
}
# par → daddy id, for the fallback chain on existing channels.
_DADDY_FALLBACK = {info["alias"]: cid for cid, info in _DADDY.items() if info["alias"]}

# Standalone DaddyLive channels (alias=None) appear as their own tile and ship a
# bundled portrait poster at resources/media/sport_posters/<id>.png — register
# their ids so _logo_for() uses it instead of the backend's generic thumbnail.
# (Any NEW standalone daddy channel added above must get a poster generated too.)
_KNOWN_POSTERS |= {cid for cid, info in _DADDY.items() if not info["alias"]}

# Seeds tried in order: the current live domain first, then dlhd.pk (the stable
# entry that 301-redirects to whatever the live domain becomes after a rotation).
_DADDY_SEEDS = ("https://dlhd.st", "https://dlhd.pk", "https://daddylive.sx")
_DADDY_DOMAIN_TTL = 6 * 3600
_daddy_domain_cache = {"url": None, "ts": 0}


def _daddy_domain():
    """Current DaddyLive base URL, discovered by following a seed's redirect
    (handles the frequent domain rotation).  Cached for _DADDY_DOMAIN_TTL."""
    c = _daddy_domain_cache
    if c["url"] and (time.time() - c["ts"]) < _DADDY_DOMAIN_TTL:
        return c["url"]
    for seed in _DADDY_SEEDS:
        try:
            from lib import requests as _rq
            r = _rq.get(seed + "/", headers={'User-Agent': _NOWTV_UA},
                        timeout=10, verify=False, allow_redirects=True)
            base = '%s://%s' % (urlparse(r.url).scheme, urlparse(r.url).netloc)
            c["url"], c["ts"] = base, time.time()
            logger.info('[Sport] daddy domain = %s' % base)
            return base
        except Exception as exc:
            logger.debug('[Sport] daddy_domain %s: %s' % (seed, exc))
    return c["url"] or "https://dlhd.st"


def _daddy_get(url, referer=None, timeout=12):
    """GET a DaddyLive page: plain (system DNS) first, DoH fallback if blocked."""
    hdrs = {'User-Agent': _NOWTV_UA, 'Accept': '*/*'}
    if referer:
        hdrs['Referer'] = referer
    try:
        from lib import requests as _rq
        r = _rq.get(url, headers=hdrs, timeout=timeout, verify=False)
        if r.status_code == 200 and r.text:
            return r.text
    except Exception as exc:
        logger.debug('[Sport] daddy_get plain %s: %s' % (url, exc))
    return _doh_get(url, headers=hdrs, timeout=timeout)


def resolve_daddy(code):
    """Use the same bounded resolver as the VM, but obtain tokens on this device."""
    from platformcode import daddy_resolver
    value = daddy_resolver.resolve(code)
    return (value[0], value[1].get('Referer', ''), value[1]) if value else None


def _daddy_ok(code):
    """True if a daddy channel currently resolves to a live HLS manifest.
    (Deny-listing is handled upstream in _channel_token_valid via _is_dead.)"""
    res = resolve_daddy(code)
    if not res:
        return False
    ok = _hls_playable(res[0], {'User-Agent': _NOWTV_UA, 'Referer': res[1]}, timeout=6)
    logger.debug('[Sport] daddy_ok %s: %s' % (code, 'OK' if ok else 'not playable'))
    return ok


def _daddy_live_ids():
    """Live Italian daddy ids + backend thumbs, from A1A124 (auto-updates as the
    backend list changes).  Falls back to the curated map keys if unreachable."""
    raw = _backend_get(_CODE_DADDY_IT)
    ids = {}
    if raw:
        try:
            for it in json.loads(raw).get('items', []):
                mr = it.get('myresolve', '') or ''
                if mr.startswith('daddyCode@@'):
                    ids[mr.split('@@', 1)[1]] = it.get('thumbnail', '') or ''
        except Exception:
            pass
    if not ids:
        ids = {cid: '' for cid in _DADDY}
    return ids


def _daddy_channels(row):
    """Standalone daddy channels for *row* (alias entries are fallbacks → excluded).
    Limited to ids present in the live backend list, so it self-updates."""
    live = _daddy_live_ids()
    out = []
    for cid, info in _DADDY.items():
        if info['alias'] or info['row'] != row or cid not in live:
            continue
        out.append({"title": info['name'], "kind": "daddy", "par": cid,
                    "fs": None, "logo": _logo_for(cid, live.get(cid, ''))})
    return out


def _daddy_fallback_listitem(par, title, art):
    """Resolve *par*'s DaddyLive Italian feed to a playable ListItem, or None."""
    dcode = _DADDY_FALLBACK.get(par)
    if not dcode:
        return None
    logger.info('[Sport] %s → DaddyLive fallback %s' % (par, dcode))
    res = resolve_daddy(dcode)
    if res:
        return _hls_listitem(res[0], title, art, referer=res[1], headers=res[2] if len(res) > 2 else None)
    return None


def daddy_listitem(item):
    """PLAY-TIME DaddyLive fallback for a channel whose primary (sky@@/freeshot)
    opened but failed in ISA (DRM "Missing KeyId", DNS-blocked CDN…).  Returns a
    playable ListItem or None (no daddy mapping, or the item is already daddy)."""
    if getattr(item, 'sport_kind', '') == 'daddy':
        return None
    par = getattr(item, 'sport_par', '')
    title = item.fulltitle or item.title or par
    art = {'thumb': item.thumbnail or '', 'icon': item.thumbnail or '',
           'poster': item.thumbnail or '', 'fanart': item.fanart or ''}
    return _daddy_fallback_listitem(par, title, art)


def _resolve_daddy_url(item):
    """Resolve the channel's DaddyLive feed to (url, referer): its own id when
    kind='daddy', else the mapped fallback id.  None if no daddy feed."""
    from platformcode.live_proof import selected
    item = selected(item)
    if item is None:
        return None
    kind = getattr(item, 'sport_kind', '')
    par = getattr(item, 'sport_par', '')
    code = par if kind == 'daddy' else _DADDY_FALLBACK.get(par)
    if not code:
        return None
    return resolve_daddy(code)


def daddy_ff_listitem(item):
    """DaddyLive feed via inputstream.ffmpegdirect — for muxed-TS streams that
    inputstream.adaptive can't decode (e.g. Zona DAZN: 'Codec id 27 require
    extradata' → video disabled).  ffmpeg's full demuxer plays them.  Works for
    any channel with a daddy feed, including kind='daddy'."""
    res = _resolve_daddy_url(item)
    if not res:
        return None
    par = getattr(item, 'sport_par', '')
    title = item.fulltitle or item.title or par
    art = {'thumb': item.thumbnail or '', 'icon': item.thumbnail or '',
           'poster': item.thumbnail or '', 'fanart': item.fanart or ''}
    logger.info('[Sport] %s → DaddyLive via ffmpegdirect' % par)
    return _ffmpeg_listitem(res[0], title, art, referer=res[1], headers=res[2] if len(res) > 2 else None)


# ── playable ListItem construction ───────────────────────────────────────────
def _clearkey_listitem(manifest, kid, key, title, art):
    li = xbmcgui.ListItem(path=manifest, offscreen=True)
    li.setLabel(title)
    li.setContentLookup(False)
    li.setProperty("inputstream", "inputstream.adaptive")
    li.setProperty("inputstream.adaptive.drm_legacy", "org.w3.clearkey|%s:%s" % (kid, key))
    hdr = ('User-Agent=%s&Referer=%s/&Origin=%s&verifypeer=false'
           % (_NOWTV_UA, _NOWTV_HOST, _NOWTV_HOST))
    li.setProperty("inputstream.adaptive.stream_headers", hdr)
    li.setProperty("inputstream.adaptive.manifest_headers", hdr)
    if art:
        li.setArt(art)
    return li


def _hls_listitem(url, title, art, referer=None, headers=None):
    li = xbmcgui.ListItem(path=url, offscreen=True)
    li.setLabel(title)
    li.setContentLookup(False)
    li.setMimeType("application/x-mpegURL")
    li.setProperty("inputstream", "inputstream.adaptive")
    li.setProperty("inputstream.adaptive.manifest_type", "hls")
    # verifypeer=false: the DaddyLive CDNs (e.g. *.phantemlis.top) serve invalid TLS
    # certs ("unable to get local issuer certificate"); ISA verifies TLS by default and
    # fails with "CCurlFile::Open Failed with code 0" before the request even goes out
    # (channel resolves + the verify=False probe passes, but won't PLAY). The probe and
    # _clearkey_listitem already disable verification — match that here.
    hdr = 'User-Agent=%s' % _NOWTV_UA
    from platformcode import live_profiles
    remote=live_profiles.profile('freeshot')
    if remote and urlparse(url).hostname == urlparse(remote['stream']).hostname:
        hdr=urlencode(live_profiles.headers(remote))
        referer=None
    if not remote and urlparse(url).hostname == 'cdn.hdm1.net':
        referer = 'https://wideiptv.top/'
    if referer:
        hdr += '&Referer=%s&Origin=%s' % (referer, referer.rstrip('/'))
    if headers:
        hdr = urlencode(headers)
    hdr += '&verifypeer=false'
    li.setProperty("inputstream.adaptive.stream_headers", hdr)
    li.setProperty("inputstream.adaptive.manifest_headers", hdr)
    if art:
        li.setArt(art)
    return li


def _ffmpeg_listitem(url, title, art, referer=None, headers=None):
    """Live HLS via inputstream.ffmpegdirect — ffmpeg's demuxer handles muxed-TS
    streams whose H.264 extradata inputstream.adaptive can't recover.  Headers go
    on the URL pipe (ffmpegdirect forwards them to ffmpeg)."""
    hdr = 'User-Agent=%s' % _NOWTV_UA
    if referer:
        hdr += '&Referer=%s&Origin=%s' % (referer, referer.rstrip('/'))
    if headers:
        hdr = urlencode(headers)
    li = xbmcgui.ListItem(path=url + '|' + hdr, offscreen=True)
    li.setLabel(title)
    li.setContentLookup(False)
    li.setMimeType("application/x-mpegURL")
    li.setProperty("inputstream", "inputstream.ffmpegdirect")
    li.setProperty("inputstream.ffmpegdirect.is_realtime_stream", "true")
    li.setProperty("inputstream.ffmpegdirect.manifest_type", "hls")
    if art:
        li.setArt(art)
    return li

def vm_iptv_listitem(item, rejected=(), release=None):
    from platformcode import live_iptv_direct_local
    grant = live_iptv_direct_local.open_grant(str(getattr(item, 'sport_par', '') or ''),
                                             rejected, release)
    if not grant:
        return None
    url, slot, lease = grant
    li = xbmcgui.ListItem(label=item.fulltitle or item.title, path=url, offscreen=True)
    li.setContentLookup(False)
    li.setMimeType('video/mp2t')
    li.setProperty('inputstream', 'inputstream.ffmpegdirect')
    li.setProperty('inputstream.ffmpegdirect.is_realtime_stream', 'true')
    li.setProperty('inputstream.ffmpegdirect.open_mode', 'curl')
    li.setProperty('prippi.iptv.slot', slot)
    li.setProperty('prippi.iptv.lease', lease)
    li.setArt({'thumb': item.thumbnail or '', 'icon': item.thumbnail or '',
               'poster': item.thumbnail or '', 'fanart': item.fanart or ''})
    return li


def _iptv_listitem(url, title, art):
    """Xtream MPEG-TS item matching TheGroove's known-good VLC transport."""
    ua = 'VLC/3.0.21 LibVLC/3.0.21'
    li = xbmcgui.ListItem(path=url + '|!User-Agent=' + ua, offscreen=True)
    li.setLabel(title)
    li.setContentLookup(False)
    li.setMimeType('video/mp2t')
    if art:
        li.setArt(art)
    return li

def resolve_iptv_attempt(item, attempt=0, max_wait=6):
    """Resolve one IPTV attempt from a different remotely-free Group-E list."""
    if not IPTV_LIVE_ENABLED:
        return None
    try:
        from platformcode import iptv_pool
        title = item.fulltitle or item.title or getattr(item, 'sport_par', '')
        art = {'thumb': item.thumbnail or '', 'icon': item.thumbnail or '',
               'poster': item.thumbnail or '', 'fanart': item.fanart or ''}
        lease_id = '%s#%d' % (title, int(attempt or 0))
        url = iptv_pool.acquire(title, lease_id, attempt=int(attempt or 0),
                               max_wait=max_wait)
        if not url:
            return None
        if '.ts' in url.lower() and '|' not in url:
            return _iptv_listitem(url, title, art)
        return _hls_listitem(url, title, art)
    except Exception as exc:
        logger.error('[IPTV] resolve attempt %s/%s: %s' %
                     (getattr(item, 'sport_par', ''), attempt, exc))
        return None


def resolve_listitem(item):
    """Resolve a live-channel Item to a playable xbmcgui.ListItem.

    Hybrid for SKY: try the heroku 'sky' ClearKey endpoint first, then fall back
    to freeshot if it fails and a fallback code exists.  Returns a ListItem or
    None.
    """
    from platformcode.live_proof import selected
    item = selected(item)
    if item is None:
        return None
    kind = getattr(item, 'sport_kind', '')
    par = getattr(item, 'sport_par', '')
    title = item.fulltitle or item.title or par
    art = {'thumb': item.thumbnail or '', 'icon': item.thumbnail or '',
           'poster': item.thumbnail or '', 'fanart': item.fanart or ''}

    if kind == 'iptv_vm':
        return vm_iptv_listitem(item)

    if kind == 'managed':
        from platformcode import managed_live
        return managed_live.listitem(par,title,art)

    if kind == 'mediahosting':
        from platformcode import mediahosting
        return mediahosting.listitem(getattr(item, 'sport_source_code', '') or
                                     getattr(item, 'sport_validated_code', ''), title, art)

    if kind == 'daddy':
        res = resolve_daddy(par)
        if res:
            return _hls_listitem(res[0], title, art, referer=res[1], headers=res[2] if len(res) > 2 else None)
        return None

    if kind == 'sky':
        sky = resolve_sky(par)
        if sky:
            return _clearkey_listitem(sky[0], sky[1], sky[2], title, art)
        fs = getattr(item, 'sport_fs', None)
        if fs:
            logger.info('[Sport] sky %s failed → freeshot fallback %s' % (par, fs))
            url = resolve_freeshot(fs)
            if url:
                return _hls_listitem(url, title, art, referer=_FREESHOT_REFERER)
        return None   # DaddyLive fallback is tried separately by the play worker

    if kind == 'freeshot':
        url = resolve_freeshot(getattr(item, 'sport_fs', None) or par)
        if url:
            return _hls_listitem(url, title, art, referer=_FREESHOT_REFERER)
        return None   # DaddyLive fallback is tried separately by the play worker

    if kind == 'daddycode':
        res = resolve_daddycode(par)
        if res:
            url, ref = res
            return _hls_listitem(url, title, art, referer=ref)
        return None

    if kind == 'iptvorg':
        url = resolve_iptvorg(par)
        if url:
            return _hls_listitem(url, title, art)
        return None

    if kind == 'iptv':
        return resolve_iptv_attempt(item, 0)

    return None


def resolve_validated_listitem(item):
    """Resolve esclusivamente la sorgente ammessa dal probe corrente."""
    from platformcode.live_proof import selected
    item = selected(item)
    if item is None:
        return None
    route = getattr(item, 'sport_validated_route', '')
    code = getattr(item, 'sport_validated_code', '')
    par = getattr(item, 'sport_par', '')
    title = item.fulltitle or item.title or par
    art = {'thumb': item.thumbnail or '', 'icon': item.thumbnail or '',
           'poster': item.thumbnail or '', 'fanart': item.fanart or ''}

    if route == 'managed':
        return resolve_listitem(item)
    if route == 'mediahosting':
        from platformcode import mediahosting
        return mediahosting.listitem(code or getattr(item, 'sport_source_code', ''), title, art)
    if route == 'sky':
        sky = resolve_sky(par)
        return (_clearkey_listitem(sky[0], sky[1], sky[2], title, art)
                if sky else None)
    if route == 'freeshot':
        url = resolve_freeshot(code or getattr(item, 'sport_fs', None) or par)
        return (_hls_listitem(url, title, art, referer=_FREESHOT_REFERER)
                if url else None)
    if route == 'daddy':
        res = resolve_daddy(code or par)
        return _hls_listitem(res[0], title, art, referer=res[1], headers=res[2] if len(res) > 2 else None) if res else None
    if route == 'primary':
        return resolve_listitem(item)
    logger.info('[Sport] %s senza sorgente validata: rifiutato' % par)
    return None


def resolve_iptvorg(display_name, quiet=False):
    """Resolve a channel from the iptv-org Italy list by matching its name."""
    if not IPTV_LIVE_ENABLED:
        return None
    m3u = _http_get(_IPTVORG_IT, timeout=10, quiet=quiet)
    if not m3u:
        return None
    lines = m3u.splitlines()
    needle = display_name.lower().split('(')[0].strip()
    for i, line in enumerate(lines):
        if line.startswith('#EXTINF') and needle in line.lower():
            for j in range(i + 1, min(i + 3, len(lines))):
                u = lines[j].strip()
                if u and not u.startswith('#'):
                    return u
    return None
