import ast
import html
import json
import re
import threading
import time
import unittest
from pathlib import Path
from tempfile import TemporaryDirectory
from types import SimpleNamespace
from urllib import parse


class CatalogueHostTest(unittest.TestCase):
    def setUp(self):
        source = Path(__file__).resolve().parents[1] / 'app/src/main/python/engine/channels/streamingcommunity.py'
        functions = {'_catalog_origin', '_current_url', 'refresh_host_on_startup',
                     '_probe_catalog_hosts', 'catalog_page', 'get_data'}
        tree = ast.parse(source.read_bytes())
        tree.body = [node for node in tree.body if isinstance(node, ast.FunctionDef) and node.name in functions]
        tmp = TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        import os
        self.env = dict(urllib_parse=parse, re=re, os=os, json=json, time=time,
                        host='https://streamingcommunityz.tech', _STALE_HOSTS=('streamingcommunityz.tech',),
                        _FALLBACKS=('https://streamingcommunityz.sarl',), _HOST_LOCK=threading.RLock(),
                        _last_host_check=None, httptools=SimpleNamespace(downloadpage=self.fetch),
                        logger=SimpleNamespace(info=print, error=print, debug=print),
                        config=SimpleNamespace(channels_data={}, get_runtime_path=lambda: tmp.name),
                        support=SimpleNamespace(scrapertools=SimpleNamespace(decodeHtmlentities=html.unescape)),
                        jsontools=SimpleNamespace(load=json.loads, update_node=lambda *_: None))
        exec(compile(tree, str(source), 'exec'), self.env)
        self.calls = []
        self.foreign_redirect = False

    def fetch(self, url, **options):
        self.calls.append(url)
        self.assertIs(options.get('verify'), True)
        if 'tech/' in url:
            return SimpleNamespace(success=False, data='', url=url)
        payload = {'props': {'sliders': [1], 'title': {'seasons': [1]}}}
        final = 'https://other.invalid/it' if self.foreign_redirect else url
        return SimpleNamespace(success=True, data='<div data-page="' + html.escape(json.dumps(payload)) + '">', url=final)

    def test_metadata_retries_same_path_on_verified_domain(self):
        props = self.env['get_data']('https://streamingcommunityz.tech/it/titles/10/season-1?test=1')['props']
        self.assertEqual(props['title']['seasons'], [1])
        self.assertEqual(self.calls, [
            'https://streamingcommunityz.tech/it/titles/10/season-1?test=1',
            'https://streamingcommunityz.sarl/it',
            'https://streamingcommunityz.sarl/it/titles/10/season-1?test=1',
        ])

    def test_startup_rejects_foreign_redirect_and_does_not_report_old_host_as_valid(self):
        self.foreign_redirect = True
        self.assertEqual(self.env['refresh_host_on_startup'](), '')
        self.assertEqual(self.env['config'].channels_data, {})
        self.assertEqual(self.env['catalog_page']('https://other.invalid/it'), '')


if __name__ == '__main__':
    unittest.main()
