"""Tests for entitled, deferred live sources; all addresses are fixtures."""
import unittest
from unittest.mock import patch

from test_live_events import bridge, sport
from platformcode import live_iptv_direct_local, managed_live


class ManagedLiveTest(unittest.TestCase):
    opaque = 'a' * 64

    def test_dazn_old_and_new_names_are_one_card_and_endpoint_matches_kodi(self):
        from platformcode import live_channel_name as names,mediahosting
        from urllib.parse import urlsplit,parse_qs
        from pathlib import Path
        import runpy
        kodi=runpy.run_path(str(Path(__file__).resolve().parents[2]/'Kodi/platformcode/mediahosting.py'))
        self.assertEqual(mediahosting.source('24'),kodi['source']('24'))
        self.assertEqual(urlsplit(mediahosting.source('24')['url']).hostname,'p5.streamhostingcdn.top')
        self.assertEqual(names.display_name('DAZN 1 FHD (BACKUP)','sport'),'DAZN')
        self.assertEqual(names.display_name('DAZN [MH]','sport'),'DAZN')
        rows=[dict(kind='mediahosting',par=id,source_code='24',title='DAZN') for id in ('dazn_mh','dazn1backup')]
        grouped=managed_live.group_rows(rows,lambda row:names.channel_key(row['title']))
        self.assertEqual(len(grouped),1)
        self.assertEqual(grouped[0]['_alternates'],[])

    def test_normalized_duplicates_keep_fallbacks_and_timeshift_is_separate(self):
        from platformcode import live_catalog,live_channel_name as names
        self.assertEqual(names.channel_name('Sky Cinema Uno + 24 (HD)'), 'Sky Cinema Uno +24')
        self.assertEqual(names.display_name('Sky Sport NBA FHD (BACKUP)','sport'),'Sky Sport Basket')
        rows=[dict(title=title,kind=kind,par=code,_catalog_id=code,_validated_route=kind)
              for title,kind,code in [('Sky Sport NBA FHD (BACKUP)','iptv_vm','b'),
                                     ('DAZN [MH]','mediahosting','dazn_mh'),
                                     ('Sky Sport Basket','freeshot','BasketIT'),
                                     ('DAZN','iptv_vm','dazn_backup')]]
        # Published order controls source preference; display order is separate.
        rows=[rows[2],rows[1],rows[0],rows[3]]
        with patch.object(sport,'get_channels',return_value=[]),\
             patch.object(live_catalog,'online_rows',return_value=rows),\
             patch.object(live_catalog,'has_current_catalog',return_value=True):
            cards=sport.build_items('sport')
        self.assertEqual([i.title for i in cards],['DAZN','Sky Sport Basket'])
        self.assertEqual(cards[1].sport_kind,'freeshot')
        self.assertEqual(len(cards[1].sport_alternates),1)

    def test_dashboard_catalog_skips_legacy_background_probe(self):
        from platformcode import live_catalog
        with patch.object(live_catalog,'has_current_catalog',return_value=True),\
             patch.dict(sport._PARSERS,{'tv':lambda:[],'sky':lambda:self.fail('legacy SKY probe'),
                                        'sport':lambda:self.fail('legacy SPORT probe')}):
            bridge._refresh_live_background()

    def test_dedi_validated_route_does_not_resolve_twice(self):
        item=bridge._to_item(dict(sport_kind='daddy',sport_validated_route='dedi',sport_validated_code='123',title='Test'))
        with patch.object(sport,'resolve_daddy',return_value=('https://example.invalid/live.m3u8','https://example.invalid/')) as resolver:
            self.assertIsNotNone(sport.resolve_validated_listitem(item))
            resolver.assert_called_once_with('123')

    def test_sky_m3u8_uses_current_cdn_and_matching_playback_headers(self):
        from urllib.parse import urlsplit,parse_qs
        with patch.object(sport,'_http_get',return_value='currentToken: "fixture+/="') as fetch:
            url=sport.resolve_freeshot('ExampleIT')
        self.assertEqual(fetch.call_args.args[0],'https://wideiptv.top/player/ExampleIT')
        self.assertEqual(urlsplit(url).hostname,'cdn.hdm1.net')
        self.assertEqual(parse_qs(urlsplit(url).query)['token'],['fixture+/='])
        li=sport._hls_listitem(url,'Example',{},referer='https://thisnot.business/')
        headers=li.getProperty('inputstream.adaptive.stream_headers')
        self.assertIn('Referer=https://wideiptv.top/',headers)
        self.assertIn('Origin=https://wideiptv.top',headers)
        with patch.object(sport,'_http_get') as fetch:
            self.assertIsNone(sport.resolve_freeshot('../unsafe'))
            fetch.assert_not_called()

    def cards(self):
        rows = [dict(title='Sky Cinema Uno', kind='managed', par='disc_' + self.opaque,
                     _validated_route='managed'),
                dict(title='Sky Cinema Uno FHD', kind='daddycode', par='2'),
                dict(title='Sky Cinema Uno +1', kind='daddycode', par='3')]
        for row in rows:
            row['_catalog_id'] = row['par']
        with patch('platformcode.live_catalog.online_rows', return_value=rows), \
                patch.object(sport, 'row_ready', return_value=True):
            return sport.build_items('sky')

    def test_primary_and_alternate_preserve_visible_channels(self):
        primary, plus_one = self.cards()
        self.assertEqual(plus_one.fulltitle, 'Sky Cinema Uno +1')
        self.assertEqual(primary.fulltitle, 'Sky Cinema Uno')
        self.assertEqual(primary.sport_kind, 'managed')
        self.assertEqual([alt.sport_par for _, alt in managed_live.alternatives(primary)], ['2'])
        url = 'https://example.invalid/stream.m3u8'
        with patch.object(live_iptv_direct_local, 'assigned_grant',
                          return_value={'slot': self.opaque, 'url':url}):
            payload = bridge.resolve(bridge._from_item(primary))
        self.assertEqual(payload['url'], url)
        self.assertEqual(payload['manifest_type'], 'hls')

    def test_when_primary_is_unavailable_use_same_channel_alternate(self):
        primary, _ = self.cards()
        raw = bridge._from_item(primary)
        url = 'https://example.invalid/alternate.m3u8'
        li = managed_live.listitem
        with patch.object(live_iptv_direct_local, 'assigned_grant',
                          return_value={'slot': self.opaque, 'url':url}):
            fallback = li(primary.sport_par, primary.fulltitle, {})
        with patch.object(live_iptv_direct_local, 'assigned_grant', return_value=None), \
                patch.object(sport, 'resolve_listitem', wraps=sport.resolve_listitem) as resolve:
            resolve.side_effect = lambda item: fallback if item.sport_par == '2' else None
            payload = bridge.resolve(raw)
            self.assertEqual((payload['url'],payload['live_source_index']), (url,1))
            with self.assertRaises(RuntimeError):
                bridge.resolve_live_attempt(raw,2)

    def test_cannot_substitute_a_different_unentitled_stream(self):
        with patch.object(live_iptv_direct_local, 'assigned_grant',
                          return_value={'slot':'b'*64,'url':'https://example.invalid/test.m3u8'}):
            self.assertIsNone(managed_live.listitem('disc_'+self.opaque,'Title',{}))


if __name__ == '__main__':
    unittest.main()
