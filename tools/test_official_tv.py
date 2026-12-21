"""Offline regression tests for the Android TV row and provider isolation."""
import io
import json
import threading
import unittest
from unittest.mock import patch

from test_live_events import sport
from platformcode import tvchannels as tv
from channels import la7, raiplay


class OfficialTV(unittest.TestCase):
    def test_rai_live_path_only_on_provider(self):
        url = raiplay.host + '/dirette/rai1'
        for value in (url, url + '.json', url + '?foo=1'):
            self.assertEqual(url + '.json', raiplay.playback_metadata_url(value))
        for value in ('https://example.invalid/dirette/rai1', url + '/../x'):
            self.assertFalse(raiplay.playback_metadata_url(value))

    def test_la7_no_guide_and_official_player_config(self):
        rows = la7.live(tv.Item(channel='la7'))
        self.assertEqual(len(rows), 2)
        config = dict(mainLiveUrl='https://example.invalid/live.mpd|https://example.invalid/live.m3u8',
                      drmTokenEndpoint='https://svc-01.la7play.it/DRM/tk.php',
                      drmLicenseServer='com.widevine.alpha|https://la7.prod.conax.cloud/widevine/license')
        html = json.dumps(dict(configurazionePlayer=config))
        with patch.object(la7.urllib_request, 'urlopen', side_effect=[
                io.BytesIO(json.dumps(html).encode()), io.BytesIO(b'{"preAuthToken":"fixture"}')]):
            video = la7.findvideos(rows[1])[0]
            self.assertEqual(video.manifest, 'mpd')
            self.assertEqual(video.drm, la7.DRM)
            self.assertIn('preAuthorization=fixture', video.license)

    def test_slow_provider_cannot_block_first_cards_or_reorder_final_row(self):
        seen = threading.Event()
        def fake(name):
            if name == 'raiplay':
                seen.wait(2)
            if name == 'discoveryplus':
                raise TimeoutError()
            return [tv.Item(channel=name, fulltitle=name)]
        snapshots = []
        def update(rows):
            snapshots.append([r.channel for r in rows])
            seen.set()
        with patch.object(tv, '_load_provider', side_effect=fake):
            cards = sport._tv_cards(tv.load(on_update=update))
        self.assertNotIn('raiplay', snapshots[0])
        self.assertEqual([r['title'] for r in cards], list(tv.PROVIDERS[:3]))


if __name__ == '__main__':
    unittest.main()
