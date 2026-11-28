import unittest
import time
from unittest.mock import patch
from test_live_events import bridge,sport
from platformcode import live_profiles,live_catalog,mediahosting


class ProfileTest(unittest.TestCase):
    def test_endpoint_and_headers_rotate_without_changing_client_code(self):
        profiles={'mediahosting':{'stream':'https://new.example.test/stream/{code}/index.m3u8','referer':'https://player.example.test/'},
                  'freeshot':{'player':'https://player.example.test/{code}','stream':'https://new.example.test/{code}/mono.m3u8?token={token}',
                              'referer':'https://player.example.test/','origin':'https://player.example.test'}}
        with patch.dict(live_catalog.STATE,{'resolvers':profiles,'received':time.monotonic()}):
            self.assertEqual(mediahosting.source('24')['url'],'https://new.example.test/stream/24/index.m3u8')
            with patch.object(sport,'_http_get',return_value='currentToken: "fixture+/="'):
                url=sport.resolve_freeshot('OneIT')
            self.assertEqual(url,'https://new.example.test/OneIT/mono.m3u8?token=fixture%2B%2F%3D')
            headers=sport._hls_listitem(url,'Test',{}).getProperty('inputstream.adaptive.stream_headers')
            self.assertIn('player.example.test',headers)
            self.assertNotIn('wideiptv.top',headers)

    def test_rejects_unsafe_profile_and_expired_config(self):
        with patch.dict(live_catalog.STATE,{'received':time.monotonic(),'resolvers':{
                'mediahosting':{'stream':'https://127.0.0.1/{code}'}}}):
            self.assertIsNone(live_profiles.profile('mediahosting'))
        with patch.dict(live_catalog.STATE,{'received':time.monotonic()-49*3600,'resolvers':{}}):
            self.assertIsNone(live_profiles.profile('freeshot'))


if __name__=='__main__':unittest.main()
