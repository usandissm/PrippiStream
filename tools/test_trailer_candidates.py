"""Verify trailer fallback and caching without making a network request."""
from pathlib import Path
import sys
from types import SimpleNamespace
import unittest
from unittest.mock import Mock, patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / 'app/src/main/python'))
import bridge


class TrailerCandidatesTest(unittest.TestCase):
    def test_transient_lookup_is_retried_and_successful_alternatives_are_cached(self):
        cold = Mock(side_effect=[TimeoutError(), ['abcdefghijk', 'lmnopqrstuv']])
        lookup = SimpleNamespace(
            _trailer_cache={}, _tmdb_get_trailer_candidates=cold,
            _youtube_search_trailer=Mock(return_value=None),
            _trailer_kind=lambda _: 'film', _cache_put=lambda cache, key, value: cache.update({key: value}),
        )
        item = SimpleNamespace(title='Test', fulltitle='Test',
                               infoLabels={'tmdb_id': '42', 'mediatype': 'movie'})
        with patch.dict(sys.modules, {'platformcode': SimpleNamespace(prippihome=lookup)}), \
                patch.object(bridge, 'init'), patch.object(bridge, '_to_item', return_value=item):
            self.assertEqual([], bridge.trailer_urls({}))
            self.assertEqual({}, lookup._trailer_cache)
            expected = ['https://www.youtube.com/watch?v=' + v for v in ('abcdefghijk', 'lmnopqrstuv')]
            self.assertEqual(expected, bridge.trailer_urls({}))
            self.assertEqual(expected, bridge.trailer_urls({}))
            self.assertEqual(2, cold.call_count)


if __name__ == '__main__':
    unittest.main()
