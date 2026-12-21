# -*- coding: utf-8 -*-
# ------------------------------------------------------------
# Canale per Rai Play
# ------------------------------------------------------------

from core.item import Item
import datetime, xbmc
import re, requests, sys

from core import jsontools, scrapertools, support, httptools
from platformcode import logger

if sys.version_info[0] >= 3:
    from concurrent import futures
    from urllib.parse import urlencode
else:
    from concurrent_py2 import futures
    from urllib import urlencode

host = support.config.get_channel_url()

@support.menu
def mainlist(item):
    top =  [('Dirette {bold}', ['/dirette', 'live', '/palinsesto/onAir.json']),
            ('Replay {bold}', ['/guidatv', 'replayMenu', '/guidatv.json'])]

    menu = [('Film {bold}', ['/film', 'menu', '/tipologia/film/index.json']),
            ('Serie italiane {bold}', ['/serieitaliane', 'menu', '/tipologia/serieitaliane/index.json']),
            ('Serie Internazionali {bold}', ['/serieinternazionali', 'menu', '/tipologia/serieinternazionali/index.json']),
            ('Programmi TV{bold}', ['/programmi', 'menu', '/tipologia/programmi/index.json']),
            ('Documentari {bold}', ['/documentari', 'menu', '/tipologia/documentari/index.json']),
            ('Bambini {bold}', ['/bambini', 'menu', '/tipologia/bambini/index.json']),
            ('Teen {bold}', ['/teen', 'menu', '/tipologia/teen/index.json']),
            ('Musica e Teatro {bold}', ['/musica-e-teatro', 'menu', '/tipologia/musica-e-teatro/index.json']),
            ('Teche Rai {bold storia}', ['/techerai', 'menu', '/tipologia/techerai/index.json']),
            ('Learning {bold}', ['/learning', 'menu', '/tipologia/learning/index.json']),
            ('Rai Italy{bold tv}', ['/raiitaly', 'menu', '/tipologia/raiitaly/index.json'])
           ]

    search = ''

    return locals()


def menu(item):
    logger.debug()

    itemlist = []
    item.disable_videolibrary = True
    action = 'peliculas'

    if item.data:
        for it in item.data:
            url = getUrl(it['path_id'])
            action = 'genres'
            itemlist.append(item.clone(title=support.typo(it['name'], 'bold'), url=url.replace('.json','.html'), genre_url=url, data='', action=action))
        support.thumb(itemlist, genre=True)
    else:
        items = item.data if item.data else requests.get(host + item.args).json()['contents']
        for it in items:
            if 'RaiPlay Slider Block' in it['type'] or 'RaiPlay Slider Generi Block' in it['type']:
                thumb = item.thumbnail
                if 'RaiPlay Slider Generi Block' in it['type']:
                    action = 'menu'
                    thumb = support.thumb('genres')
                itemlist.append(item.clone(title=support.typo(it['name'], 'bold'), data=it.get('contents', item.data), thumbnail=thumb, action=action))
    return itemlist


def genres(item):
    itemlist = []
    items = requests.get(getUrl(item.genre_url)).json()['contents']
    for title, it in items.items():
        if it: itemlist.append(item.clone(title=support.typo(title, 'bold'), data=it, action='peliculas', thumbnail=support.thumb('az')))
    return itemlist


def search(item, text):
    logger.debug(text)

    url = host + "/atomatic/raiplay-search-service/api/v1/msearch"

    payload = {
        "templateIn": "6470a982e4e0301afe1f81f1",
        "templateOut": "6516ac5d40da6c377b151642",
        "params": {
            "param": text,
            "from": 0,
            "sort": "relevance",
            "size": 40,
            "additionalSize": 24,
            "onlyVideoQuery": False,
            "onlyProgramsQuery": False
        }
    }

    headers = {
        "User-Agent": httptools.get_user_agent(),
        "Referer": host + "/",
        "Content-Type": "application/json"
    }

    try:
        res = requests.post(url, json=payload, headers=headers, timeout=7).json()
        item.data = res.get("agg", {}).get("titoli", {}).get("cards", [])
        if getattr(item, '_app_relevant_search', False):
            item.data = relevant_search_cards(item.data, text)
        return addinfo(item.data, item)

    except Exception as e:
        support.logger.error("Errore ricerca RaiPlay: %s" % e)
        return []


def exact_program(item, text):
    """Look up the canonical programme independently of the search index."""
    words = re.findall(r'[^\W_]+', str(text or '').casefold())
    if not words or len(words) > 8:
        return []
    slug = ''.join(words)
    if not slug.isascii() or not 2 <= len(slug) <= 64:
        return []
    try:
        response = requests.get(host + '/programmi/' + slug + '.json', timeout=(3, 5))
        if response.status_code != 200:
            return []
        doc = response.json()
        info = doc.get('program_info') or {}
        title = info.get('name') or ''
        if re.findall(r'[^\W_]+', title.casefold()) != words or not info.get('path_id'):
            return []
        if info.get('layout') != 'multi' or not doc.get('blocks'):
            return []
        url = getUrl('/programmi/' + slug)
        video_url = getUrl(info['path_id'])
        return [item.clone(title=support.typo(title, 'bold'), fulltitle=title,
                           show=title, contentSerieName=title, contentType='tvshow',
                           url=url, video_url=video_url, action='episodios',
                           **program_presentation(info))]
    except (ValueError, TypeError, AttributeError, requests.RequestException):
        return []


def relevant_search_cards(cards, text):
    """Skip fuzzy matches the Android bridge would discard after enrichment."""
    def normalized(value):
        return ' '.join(re.findall(r'[^\W_]+', str(value or '').casefold()))
    query = normalized(text)
    if not query:
        return []
    selected = []
    for card in cards:
        if not isinstance(card, dict):
            continue
        title = normalized(card.get('titolo') or card.get('name') or card.get('episode_title'))
        if not title or (' ' + query + ' ' not in ' ' + title + ' '
                         and not query.startswith(title + ' ')):
            continue
        selected.append((title != query, card))
    return [card for _, card in sorted(selected, key=lambda match: match[0])[:12]]


def program_presentation(info):
    images = info.get('images') or {}
    landscape = images.get('landscape') or ''
    portrait = images.get('portrait_logo') or images.get('portrait') or landscape
    description = info.get('description') or ''
    return dict(thumbnail=getUrl(portrait), fanart=getUrl(landscape), plot=description)


def programme_info(video_url):
    from urllib.parse import urlsplit
    parsed = urlsplit(video_url)
    if parsed.scheme != 'https' or parsed.netloc != urlsplit(host).netloc or not re.fullmatch(
            r'/programmi/[a-zA-Z0-9_-]+\.json', parsed.path):
        return {}
    response = requests.get(video_url, timeout=(3, 5))
    if response.status_code != 200:
        return {}
    return response.json().get('program_info') or {}


def peliculas(item):
    logger.debug()
    return addinfo(item.data, item)


def episodios(item):
    logger.debug()
    itemlist = []

    if item.data:
        items = item.data
    elif item.season_url:
        items = requests.get(item.season_url).json()['items']
    elif item.video_url:
        items = requests.get(item.video_url).json()['blocks']

    if 'sets' in items[0]:
        if len(items) > 1:
            itemlist = epMenu(item.clone(data=items))
        else:
            if len(items[0]['sets']) > 1:
                itemlist = epMenu(item.clone(data=items[0]['sets']))
            else:
                items = requests.get(getUrl(items[0]['sets'][0]['path_id'])).json()['items']

    if not itemlist:
        itemlist = addinfo(items, item)
    # itemlist.sort(key=lambda it: (it.season, it.episode))
    return itemlist


def epMenu(item):
    video_url = ''
    itemlist = []
    for it in item.data:
        if 'sets' in it:
            itemlist.append(item.clone(title=support.typo(it['name'], 'bold'), data=[it]))
        else:
            itemlist.append(item.clone(title=support.typo(it['name'], 'bold'), season_url=getUrl(it['path_id']), data=''))
    # itemlist.sort(key=lambda it: it.title)
    return itemlist


def live(item):
    logger.debug()
    itemlist = []
    item.forcethumb = True
    items = requests.get(getUrl(item.args), timeout=(4, 8)).json()['on_air']
    for it in items:
        title = it['channel']
        url = '{}/dirette/{}'.format(host, title.lower().replace(' ',''))
        current = it.get('currentItem') or {}
        following = it.get('nextItem') or {}
        fanart = getUrl(current.get('image') or '')
        plot = '[B]{}[/B]\n{}\n\nA Seguire: [B]{}[/B]\n{}'.format(
            current.get('name') or '', current.get('description') or '',
            following.get('name') or '', following.get('description') or '')
        itemlist.append(item.clone(title=title, fulltitle=title, fanart=fanart, plot=plot, url=url, video_url=url + '.json', action='findvideos'))
    itemlist.sort(key=lambda it: support.channels_order.get(it.fulltitle, 999))
    support.thumb(itemlist, live=True)
    return itemlist


def replayMenu(item):
    logger.debug()

    # create day and month list
    days = []
    months = []
    try:
        days.append(xbmc.getLocalizedString(17))
        for day in range(11, 17): days.append(xbmc.getLocalizedString(day))
        for month in range(21, 33): months.append(xbmc.getLocalizedString(month))
    except:  # per i test, xbmc.getLocalizedString non è supportato
        days.append('dummy')
        for day in range(11, 17): days.append('dummy')
        for month in range(21, 33): months.append('dummy')

    # make menu
    itemlist = []
    today = datetime.date.today()
    for d in range(7):
        day = today - datetime.timedelta(days=d)
        dayName = days[int(day.strftime("%w"))]
        dayNumber = day.strftime("%d")
        monthName = months[int(day.strftime("%m"))-1]
        title = '{} {} {}'.format(dayName, dayNumber, monthName)
        itemlist.append(item.clone(title = support.typo(title, 'bold'),
                                   action='replayChannels',
                                   date=day.strftime("%d-%m-%Y")))
    return itemlist


def replayChannels(item):
    logger.debug()
    itemlist = []
    items = requests.get(getUrl(item.args)).json()['channels']

    for it in items:
        if 'RaiPlay' in it['name']: continue
        url = '{}?channel={}&date={}'.format(item.url, it['absolute_path'], item.date)
        channel_url = '{}/palinsesto/app/{}/{}.json'.format(host, it['absolute_path'], item.date)
        itemlist.append(item.clone(title=support.typo(it['label'], 'bold'),
                                   fulltitle=it['label'],
                                   url=url,
                                   channel_url=channel_url,
                                   action='replay'))
    itemlist.sort(key=lambda it: support.channels_order.get(it.fulltitle, 999))
    support.thumb(itemlist, live=True)
    return itemlist


def replay(item):
    logger.debug()

    def itInfo(it):
        info = requests.get(getUrl(it['program']['info_url'])).json()
        image = getUrl(info['images']['landscape'])
        return item.clone(title = '{} - {}'.format(it['hour'], it['name']),
                         thumbnail = image,
                         fanart = image,
                         plot = info['description'],
                         url = getUrl(it['weblink']),
                         video_url = getUrl(it['path_id']),
                         action = 'findvideos',
                         forcethumb = True)


    itemlist = []
    items = requests.get(item.channel_url).json().get('events', {})
    now = datetime.datetime.now()
    h = int('{}{:02d}'.format(now.hour, now.minute))
    today = now.strftime('%d-%m-%Y')
    with futures.ThreadPoolExecutor() as executor:
        itlist = [executor.submit(itInfo, it) for it in items if it['has_video'] and (int(it['hour'].replace(':','')) <= h or item.date != today)]
        for res in futures.as_completed(itlist):
            if res.result():
                itemlist.append(res.result())
    if not itemlist:
        return [Item(title='Non ci sono Replay per questo Canale')]
    itemlist.sort(key=lambda it: it.title)
    return itemlist


def playback_metadata_url(*values):
    """Rebuild the official JSON URL from older CW entries' public page."""
    from urllib.parse import urlsplit, urlunsplit
    for candidate in values:
        if not isinstance(candidate, str) or not candidate:
            continue
        parsed = urlsplit(getUrl(candidate))
        if parsed.scheme != 'https' or parsed.netloc != urlsplit(host).netloc:
            continue
        path = parsed.path
        if re.fullmatch(r'/dirette/[A-Za-z0-9_-]+(?:\.json)?', path):
            return urlunsplit((parsed.scheme, parsed.netloc, path if path.endswith('.json') else path + '.json', '', ''))
        if path.startswith('/video/') and path.endswith('.html'):
            path = path[:-5] + '.json'
        if re.fullmatch(r'/programmi/[A-Za-z0-9_-]+', path):
            path += '.json'
        if path.startswith(('/video/', '/programmi/')) and path.endswith('.json'):
            return urlunsplit((parsed.scheme, parsed.netloc, path, '', ''))
    return ''


def playback_source(item):
    """Resolve Rai's own playback URL and keep its official DRM configuration."""
    logger.debug()

    metadata_url = playback_metadata_url(item.video_url, item.url)
    if not metadata_url:
        return []
    result = requests.get(metadata_url, timeout=(4, 8))
    result.raise_for_status()
    res = result.json()

    if 'first_item_path' in res:
        result = requests.get(getUrl(res['first_item_path']), timeout=(4, 8))
        result.raise_for_status()
        res = result.json()

    content_url = res['video']['content_url']
    if not content_url:
        return []
    relinker = content_url + ('&' if '?' in content_url else '?') + 'output=56'
    url, lic = support.match(relinker, patron=r'content"><!\[CDATA\[([^\]]+)(?:.*?"WIDEVINE","licenceUrl":"([^"]+))?').match
    if not url or not url.startswith(('https://', 'http://')):
        return []
    
    if lic:
        item.drm = 'com.widevine.alpha'
        if "anycast.nagra.com" in lic:
                posAuth = lic.find("?Authorization")
                license_headers = {
                    "Accept":"application/octet-stream",
                    "Content-Type":"application/octet-stream",
                    'Nv-Authorizations': lic[posAuth + 15:]  ,                    
                    'User-Agent': httptools.get_user_agent()
                }
                lic = lic[:posAuth]
                item.license = lic + '|' + urlencode(license_headers) + '|R{SSM}|'
        else:
            item.license = lic + '||R{SSM}|'

    return [item.clone(action='play', server='directo', url=url,
                       manifest='mpd' if item.drm else 'hls', no_return=True)]


def findvideos(item):
    sources = playback_source(item)
    return support.server(sources[0], itemlist=sources, Download=False, Videolibrary=False) if sources else []


def getUrl(url):
    logger.debug()

    if url.startswith("/raiplay/"): url = url.replace("/raiplay/", host +'/')
    elif url.startswith("//"): url = "https:" + url
    elif url.startswith("/"): url = host + url

    url = url.replace(".html?json", ".json").replace("/?json",".json").replace("?json",".json").replace(" ", "%20")
    logger.debug('URL', url)
    return url


def addinfo(items, item):
    def itInfo(n, key, item):
        logger.debug()
        item.forcethumb = True
        episode = 0
        season = 0
        
        if key.get('type','') == 'RaiPlay Link Item':
            return ''
        
        search_card = key if getattr(item, '_app_relevant_search', False) and key.get('titolo') else None
        if key.get('titolo', ''):
            key = requests.get(getUrl(key['path_id']), timeout=6).json()['program_info']

        inline_episode = (getattr(item, '_app_rai_inline_episodes', False)
                          and key.get('type') == 'RaiPlay Video Item'
                          and key.get('path_id') and key.get('images'))
        if inline_episode:
            info = key
        elif 'info_url' in key and not search_card:
            info = requests.get(getUrl(key['info_url']), timeout=5)
            if info.status_code != 200:
                info = {}
            else:
                info = info.json()
        else:
            info = key if search_card else {}
        
        details = info.get('details',{})
        for detail in details:
            if detail['key'] == 'season':
                s = scrapertools.find_single_match(str(detail['value']), r'(\d+)')
                if s: season = int(s)
            if detail['key'] == 'episode':
                e = scrapertools.find_single_match(str(detail['value']), r'(\d+)')
                if e: episode = int(e)

        images = info.get('images', {})
        fanart = images.get('landscape', '')
        thumb = images.get('portrait_logo', '')
        if not thumb: thumb = fanart or ((search_card or {}).get('immagine') or '')
        title = key.get('name', '')
        if key.get('episode_title'):
            title = key.get('episode_title')
            if episode:
                title = '{:02d}. {}'.format(episode, title)
                if season:
                    title = '{}x{}'.format(season, title)

        it = item.clone(title=support.typo(title, 'bold'),
                        data='',
                        fulltitle=title,
                        show=title,
                        thumbnail= getUrl(thumb),
                        fanart=getUrl(fanart),
                        url=getUrl(key.get('weblink', '')),
                        video_url=getUrl(key['path_id']),
                        season=season,
                        episode=episode,
                        plot=info.get('description') or (key.get('vanity', '') if inline_episode else ''),
                        order=n)

        if 'Genere' not in key.get('sub_type', '') and ('layout' not in key or key['layout'] == 'single'):
            it.action = 'findvideos'
            it.contentTitle = it.fulltitle
        else:
            it.action = 'episodios'
            it.contentType = 'tvshow'
            it.contentSerieName = it.fulltitle
        return it

    itemlist = []
    with futures.ThreadPoolExecutor() as executor:
        itlist = [executor.submit(itInfo, n, it, item) for n, it in enumerate(items)]
        for res in futures.as_completed(itlist):
            try:
                match = res.result()
                if match:
                    itemlist.append(match)
            except Exception:
                if not getattr(item, '_app_relevant_search', False):
                    raise
    itemlist.sort(key=lambda it: it.order)
    return itemlist

