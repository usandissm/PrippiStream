"""Build an ordinary media item from an entitled discovery grant."""
import re
from urllib.parse import urlsplit

_KINDS = {'managed','sky','freeshot','daddy','daddycode','mediahosting','iptv_vm'}
_FIELDS = {'sport_kind':'kind','sport_par':'par','sport_fs':'fs',
           'sport_validated_route':'_validated_route','sport_validated_code':'_validated_code',
           'sport_source_code':'source_code'}


def group_rows(rows, identity):
    """Keep the first card, with deferred opaque descriptors in playback order."""
    groups = {}
    for row in rows:
        key = identity(row)
        if key not in groups:
            groups[key] = (dict(row, _alternates=[]), {descriptor_key(row)})
            continue
        card, seen = groups[key]
        token = descriptor_key(row)
        if row.get('kind') not in _KINDS or token in seen or len(card['_alternates'])>=4:
            continue
        seen.add(token)
        card['_alternates'].append({field:row.get(name) or '' for field,name in _FIELDS.items()})
    return [card for card,_ in groups.values()]


def descriptor_key(row):
    if row.get('kind')=='mediahosting':
        return ('mediahosting',row.get('source_code') or row.get('_validated_code') or row.get('par'))
    return tuple(row.get(name) or '' for name in _FIELDS.values())


def alternatives(item, index=0):
    rows = getattr(item,'sport_alternates',None)
    if not isinstance(rows,list):
        return
    for offset in range(max(index,0),min(len(rows),4)):
        row = rows[offset]
        if not isinstance(row,dict) or row.get('sport_kind') not in _KINDS:
            continue
        yield offset+1,item.clone(sport_alternates=[],**{key:row.get(key) or '' for key in _FIELDS})


def listitem(channel, title, art):
    if not isinstance(channel,str) or not re.fullmatch(r'disc_[a-f0-9]{64}',channel):
        return None
    import xbmcgui
    from platformcode.live_iptv_direct_local import assigned_grant
    grant = assigned_grant(channel)
    if not grant or grant.get('slot') != channel[5:]:
        return None
    url = grant['url']
    try:
        parsed = urlsplit(url)
        if parsed.scheme != 'https' or not parsed.hostname or parsed.username or parsed.fragment or parsed.port not in (None,443):
            return None
    except ValueError:
        return None
    manifest = parsed.path.rsplit('.',1)[-1].lower()
    media_types = {'ts':'video/mp2t','m3u8':'application/x-mpegURL','mpd':'application/dash+xml'}
    if manifest not in media_types:
        return None
    item = xbmcgui.ListItem(label=title,path=url,offscreen=True)
    item.setMimeType(media_types[manifest])
    item.setContentLookup(False)
    item.setArt(art)
    if manifest == 'mpd':
        item.setProperty('inputstream','inputstream.adaptive')
        item.setProperty('inputstream.adaptive.manifest_type','mpd')
    return item
