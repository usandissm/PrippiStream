"""Exercise the actual Kodi search worker without Kodi, credentials or network."""
import ast
from pathlib import Path
import sys
import threading
import time
from types import SimpleNamespace as NS
import unittest
from unittest.mock import Mock, patch

ROOT = Path(__file__).resolve().parents[1]
tree = ast.parse((ROOT / 'platformcode/prippihome.py').read_text(encoding='utf-8-sig'))
worker = next(n for n in ast.walk(tree) if isinstance(n, ast.FunctionDef)
              and n.name == '_run_search_thread')


class SearchTests(unittest.TestCase):
    def setUp(self):
        self.items = []
        self.grid = Mock()
        self.grid.getSelectedPosition.return_value = 0
        self.grid.reset.side_effect = self.items.clear
        self.visible = threading.Event()
        self.ui = NS(_query='Belve', _active_filter='all', _lock=threading.Lock(),
                     _items=[], _all_items=[], _cancelled=threading.Event(),
                     _search_done=threading.Event(), _set_progress=Mock(),
                     getControl=lambda _: self.grid, _update_hero=Mock(),
                     _populate_grid=lambda cards: (self.items.extend(cards), self.visible.set()),
                     _update_count_label=Mock())
        self.sc = NS(host='https://example.invalid', get_data=Mock(return_value={
            'props': {'titles': {'data': [{'id': 42, 'name': 'Belve'}]}}}))
        self.rai = NS(search=Mock(return_value=[]), exact_program=Mock(return_value=[]))
        self.mods = {'channels': NS(streamingcommunity=self.sc, raiplay=self.rai),
                     'channels.raiplay': self.rai,
                     'channels.mediasetplay': NS(search=Mock(return_value=[])),
                     'channels.la7': NS(search=Mock(return_value=[]))}
        self.env = dict(threading=threading, Item=NS, logger=Mock(),
                        SEARCH_WL_SC=160, SEARCH_LOADING=10, SEARCH_NORESULTS=11,
                        _search_provider_cache_get=lambda *_: (False, []),
                        _search_provider_cache_put=Mock(), _is_pagination_item=lambda _: False,
                        _classify_search_item=lambda _: 'film',
                        _build_item=lambda raw, host: self.card(raw['name']))
        exec(compile(ast.Module(body=[worker], type_ignores=[]), '<search>', 'exec'), self.env)

    @staticmethod
    def card(title):
        return NS(fulltitle=title, thumbnail='img', action='findvideos', year='', infoLabels={})

    def run_search(self):
        with patch.dict(sys.modules, self.mods):
            self.env['_run_search_thread'](self.ui)
        self.assertTrue(self.ui._search_done.is_set())
        self.assertEqual(self.items, self.ui._items)

    def test_sc_visible_before_slow_catalogue(self):
        def slow(*args):
            return [self.card('Belve Crime')] if self.visible.wait(2) else []
        self.rai.search.side_effect = slow
        self.run_search()
        self.assertEqual([x.channel for x in self.items], ['streamingcommunity', 'raiplay'])

    def test_duplicate_and_exact_show(self):
        self.rai.search.return_value = [self.card('Belve'), self.card('Unrelated')]
        series = self.card('Belve')
        series.action = 'episodios'
        self.rai.exact_program.return_value = [series]
        self.run_search()
        self.assertEqual([(x.channel, x._search_type) for x in self.items],
                         [('streamingcommunity', 'film'), ('raiplay', 'serie')])

    def test_sc_down(self):
        self.sc.get_data.side_effect = TimeoutError
        self.mods['channels.la7'].search.return_value = [self.card('Speciale Belve')]
        self.run_search()
        self.assertEqual([x.channel for x in self.items], ['la7'])

    def test_sc_response_after_original_deadline(self):
        monotonic = time.monotonic
        offset = [0]
        def late(*args):
            offset[0] = 63
            threading.Event().wait(0.05)
            return {'props': {'titles': [{'id': 42, 'name': 'Belve'}]}}
        self.sc.get_data.side_effect = late
        with patch('time.monotonic', side_effect=lambda: monotonic() + offset[0]):
            self.run_search()
        self.assertEqual([x.channel for x in self.items], ['streamingcommunity'])

    def test_nested_and_encoded(self):
        self.ui._query = 'A & B'
        self.sc.get_data.return_value = {'props': {'titles': [[None, {'id': 1, 'name': 'A & B'}]]}}
        self.run_search()
        self.sc.get_data.assert_called_once_with('https://example.invalid/it/search?q=A%20%26%20B')
        self.assertEqual(len(self.items), 1)


if __name__ == '__main__':
    unittest.main()
