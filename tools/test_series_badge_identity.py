#!/usr/bin/env python3
import json
import pathlib
import sys
import types
import unittest
from unittest.mock import patch, mock_open

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1] / 'app/src/main/python'))
from bridge import _series_badge_exact_id, series_badge_tmdb


class SeriesBadgeIdentityTest(unittest.TestCase):
    def test_selects_resurrection_without_inheriting_original_dexter(self):
        hits = [{'id': 1, 'name': 'Dexter'}, {'id': 2, 'name': 'Dexter: Resurrection'}]
        self.assertEqual('2', _series_badge_exact_id(hits, 'Dexter Resurrection', '2025'))
        self.assertEqual('', _series_badge_exact_id(hits, 'Dexter: New Blood', '2025'))

    def test_does_not_guess_between_exact_names(self):
        hits = [{'id': 1, 'name': 'Same Name', 'first_air_date': '2000-01-01'},
                {'id': 2, 'original_name': 'Same Name', 'first_air_date': '2025-01-01'}]
        self.assertEqual('', _series_badge_exact_id(hits, 'Same Name', None))
        self.assertEqual('2', _series_badge_exact_id(hits, 'Same Name', 2025))

    def test_sparse_home_card_uses_metadata_search_only(self):
        tmdb = types.ModuleType('core.tmdb')
        tmdb.host = 'https://metadata.invalid'
        tmdb.api = 'test'
        data = b'{"results":[{"id":2,"original_name":"Dexter: Resurrection"}]}'
        with patch.dict(sys.modules, {'core.tmdb': tmdb}), patch('bridge.init'), \
                patch('urllib.request.urlopen', mock_open(read_data=data)) as request:
            identity = series_badge_tmdb(json.dumps({'fulltitle': 'Dexter Resurrection', 'contentType': 'tvshow'}))
        self.assertEqual('2', identity)
        url = request.call_args.args[0]
        self.assertTrue(url.startswith('https://metadata.invalid/search/tv?'))
        self.assertIn('query=Dexter+Resurrection', url)
        self.assertEqual(4, request.call_args.kwargs['timeout'])


if __name__ == '__main__':
    unittest.main()
