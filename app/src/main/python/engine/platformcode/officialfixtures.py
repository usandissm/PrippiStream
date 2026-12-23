"""VM fixture snapshot: public schedule metadata only, never playback addresses."""
import json
import os
import time
import threading
from datetime import datetime
from urllib.request import Request, urlopen
from platformcode import config, eventtime
from platformcode.live_catalog import URL as CATALOG_URL
URL = CATALOG_URL.rsplit('/',1)[0] + '/fixtures'
_lock = threading.Lock()
_next = 0

def refresh_if_due():
    global _next
    if not _lock.acquire(False):
        return False
    try:
        if time.monotonic() < _next:
            return False
        _next = time.monotonic() + 60
        before = cached()
        return refresh() != before
    finally:
        _lock.release()
_MAX_AGE=6*3600

def _path():
    return os.path.join(config.get_data_path(),'verified_fixtures.json')

def parse(doc, now=None):
    now=now or time.time()
    if doc.get('version')!=1 or not 0<=now-int(doc.get('updated',0))<=_MAX_AGE:
        return []
    out=[]
    for row in doc.get('events',[]):
        try:
            if row['state'] not in ('pre','in'):continue
            start=datetime.fromisoformat(row['start'].replace('Z','+00:00'))
            if start.tzinfo is None:continue
            local=eventtime.rome_from_utc(start)
            date,clock=local.strftime('%d/%m/%Y'),local.strftime('%H:%M')
            teams=row['home']+' vs '+row['away']
            league=row['league']
            if not all(isinstance(s,str) and 0<len(s)<=250 for s in (teams,league)):continue
            out.append(dict(date=date,time=clock,teams=teams,league=league,
                  fulltitle='%s %s %s (%s)'%(date[:5],clock,teams,league),
                  start_utc=start.isoformat(),timezone='Europe/Rome',
                  time_basis=eventtime.TIME_BASIS_VERSION, official_fixture=True,
                  official_id=row['id'],calendar_only=True,sources=[]))
        except (ValueError,TypeError,KeyError,AttributeError):continue
    return out

def cached():
    try:
        with open(_path(),encoding='utf-8') as f:return parse(json.load(f))
    except (OSError,ValueError,TypeError):return []

def refresh():
    try:
        with urlopen(Request(URL,headers={'User-Agent':'PrippiStream-Live/1.0'}),timeout=6) as r:
            doc=json.loads(r.read(262145))
        if doc.get('version')!=1 or not isinstance(doc.get('events'),list) or not 0<=time.time()-int(doc.get('updated',0))<=_MAX_AGE:return cached()
        path=_path()
        os.makedirs(os.path.dirname(path),exist_ok=True)
        with open(path+'.tmp','w',encoding='utf8') as f:json.dump(doc,f,ensure_ascii=False)
        os.replace(path+'.tmp',path)
    except (OSError,ValueError,TypeError):pass
    return cached()
