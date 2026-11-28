"""Declarative, authenticated Live endpoint profiles. Never execute server code."""
import re
from urllib.parse import urlsplit, quote

_ALLOWED = {'stream','player','referer','origin','user_agent'}


def profile(kind):
    from platformcode import live_catalog
    import time
    with live_catalog.LOCK:
        if not live_catalog.STATE.get('received') or time.monotonic()-live_catalog.STATE['received']>48*3600:
            return None
        value=live_catalog.STATE.get('resolvers',{}).get(kind)
    if kind not in ('mediahosting','freeshot') or not isinstance(value,dict):
        return None
    result={}
    for key, item in value.items():
        if key not in _ALLOWED or not isinstance(item,str) or len(item)>2048 or re.search(r'[\r\n\x00|\\\\]',item):
            return None
        if re.search(r'\{(?!code\}|token\})',item):
            return None
        if key!='user_agent':
            try:
                parsed=urlsplit(item.replace('{code}','123').replace('{token}','fixture'))
                if (parsed.scheme!='https' or not parsed.hostname or '.' not in parsed.hostname or
                    parsed.username or parsed.password or parsed.fragment or parsed.port not in (None,443) or
                    re.fullmatch(r'[0-9.]+',parsed.hostname) or parsed.hostname.endswith('.local')):
                    return None
            except ValueError:
                return None
        result[key]=item
    if not result.get('stream') or (kind=='freeshot' and not result.get('player')):
        return None
    return result


def address(template, code, token=''):
    return template.replace('{code}',quote(str(code),safe='')).replace('{token}',quote(token,safe=''))


def headers(config):
    return {name:config[key] for key,name in
            (('referer','Referer'),('origin','Origin'),('user_agent','User-Agent')) if config.get(key)}
