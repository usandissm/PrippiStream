"""Legacy downloads preserve online identities without exposing media credentials."""
from pathlib import Path
import runpy
import unittest
from unittest.mock import patch

setup = runpy.run_path(str(Path(__file__).with_name('test_live_events.py')), run_name='download_setup')
bridge = setup['bridge']
from core.item import Item

class MetadataTest(unittest.TestCase):
    def test_polling_reuses_metadata_and_changed_identity_invalidates_it(self):
        bridge._DOWNLOAD_CONTENT_CACHE.clear()
        item = Item(title='Cached episode', channel='streamingcommunity', contentType='episode')
        original = bridge._from_item
        with patch.object(bridge, '_from_item', wraps=original) as decode:
            first = bridge._download_content({'item_url': item.tourl(), 'progress': 10})
            second = bridge._download_content({'item_url': item.tourl(), 'progress': 99})
            self.assertEqual(first, second)
            self.assertEqual(1, decode.call_count)
            item.title = 'New metadata'
            self.assertEqual('New metadata', bridge._download_content({'item_url': item.tourl()})['title'])
            self.assertEqual(2, decode.call_count)

    def test_missing_or_invalid_metadata_is_not_cached_as_another_entry(self):
        bridge._DOWNLOAD_CONTENT_CACHE.clear()
        a = bridge._download_content({'item_url': 'invalid', 'key': 'a', 'title': 'First'})
        b = bridge._download_content({'item_url': 'invalid', 'key': 'b', 'title': 'Second'})
        self.assertEqual('First', a['title'])
        self.assertEqual('Second', b['title'])

    def test_old_item_url_recovers_episode_and_provider_parent(self):
        item = Item(title='Episodio 2', channel='streamingcommunity', contentType='episode',
                    contentSeason=1, contentEpisodeNumber=2, contentSerieName='Serie',
                    infoLabels={'mediatype': 'episode', 'tvshowtitle': 'Serie'})
        item._app_series_parent = {'title': 'Serie', 'id': '42', 'contentType': 'tvshow'}
        item._app_media_url = 'https://example.invalid/signed'
        item._app_media_headers = {'Cookie': 'secret'}
        result = bridge._download_content({'item_url': item.tourl()})
        self.assertEqual('streamingcommunity', result['channel'])
        self.assertEqual(2, result['infoLabels']['episode'])
        self.assertEqual('42', result['_app_series_parent']['id'])
        self.assertNotIn('_app_media_url', result)
        self.assertNotIn('_app_media_headers', result)

    def test_new_download_retains_full_queue_metadata(self):
        item = Item(title='One', contentType='episode')
        item._app_episode_queue = [{'title': 'One'}, {'title': 'Two'}]
        entry = {'item_url': item.tourl()}
        self.assertNotIn('_app_episode_queue', bridge._download_content(entry))
        self.assertEqual(2, len(bridge._download_content(entry, include_queue=True)['_app_episode_queue']))
        self.assertNotIn('_app_episode_queue', bridge._download_content(entry))

    def test_damaged_legacy_metadata_has_safe_fallback(self):
        result = bridge._download_content({'key':'old', 'title':'Film', 'type':'movie'})
        self.assertEqual('Film', result['title'])
        self.assertEqual('old', result['id'])

if __name__ == '__main__':
    unittest.main()
