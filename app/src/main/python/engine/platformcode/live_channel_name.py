"""Display names used in the desktop Live rows and IPTV fallback."""
import re

SUFFIX = re.compile(
    r'\s*(?:\[\s*(?:FHD|FLH|HD|SD|UHD|4K|BACKUP|FS|MH)\s*\]'
    r'|\(\s*(?:backup|buffering|principale|fibra(?: top)?|serie [ab]|fhd|hd|sd|uhd|4k|fs|mh|ht)\s*\)'
    r'|\s+(?:full\s*hd|fhd|flh|hd|sd|uhd|4k|hevc|hdr|backup|buffering|italy|italia))\s*$',
    re.I,
)


def channel_name(value):
    name = ' '.join(str(value or '').split())
    while True:
        shorter = SUFFIX.sub('', name).strip()
        if shorter == name:
            break
        name = shorter
    name = re.sub(r'\s*\+\s*(1|24)$', r' +\1', name)
    name = re.sub(r'^Sky (?:Sport|Calcio) (?:\d+\s*\()?((?:25[1-9]))\)?$',
                  r'Sky Sport \1', name, flags=re.I)
    return name


def channel_key(value):
    return re.sub(r'[^a-z0-9]', '', channel_name(value).casefold().replace('+', 'plus'))


def display_name(value, group):
    name=channel_name(value)
    aliases={'dazn':'DAZN','dazn1':'DAZN','tg24':'Sky TG24','skytg24':'Sky TG24',
             'skyhistory':'History','historychannel':'History','skycomedycentral':'Comedy Central',
             'skysportnba':'Sky Sport Basket','skyacisporttv':'ACI Sport TV',
             'sport1':'Sky Sport Uno','skysport1':'Sky Sport Uno'}
    key=channel_key(name)
    if key in aliases:
        return aliases[key]
    if group=='sport' and re.match(r'^sport\s',name,re.I):
        name='Sky '+name
    if re.match(r'^sky\b',name,re.I):
        name=re.sub(r'\b(\w+)',lambda m:m[1].capitalize(),name)
        name=re.sub(r'\bF1\b','F1',name,flags=re.I)
        name=re.sub(r'\bMotogp\b','MotoGP',name)
    return name


SPORT_ORDER=['DAZN','DAZN 1','DAZN 2','Sky Sport 24','Sky Sport Uno','Sky Sport Calcio',
             'Sky Sport Football','Sky Sport Arena','Sky Sport Mix','Sky Sport Max',
             'Sky Sport Tennis','Sky Sport Golf','Sky Sport Basket','Sky Sport F1','Sky Sport MotoGP']


def sport_sort_key(row):
    title=display_name(row.get('title',''),'sport')
    key=channel_key(title)
    order={channel_key(value):i for i,value in enumerate(SPORT_ORDER)}
    number=re.fullmatch(r'Sky Sport (25[1-9])',title,re.I)
    return (order.get(key,100+int(number[1])-251 if number else 200),
            re.sub(r'\d+',lambda m:m[0].zfill(5),key))
