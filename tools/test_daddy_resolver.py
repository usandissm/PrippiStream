"""Offline resolver/header contract shared by Android and Kodi."""
import ast
import importlib.util
from pathlib import Path
import sys
import types
import unittest
from unittest.mock import patch
from urllib.parse import urlencode, urlparse, parse_qs

ROOT = Path(__file__).resolve().parents[1]
ENGINE = ROOT / 'app/src/main/python/engine/platformcode'
spec = importlib.util.spec_from_file_location('daddy_resolver', ENGINE / 'daddy_resolver.py')
resolver = importlib.util.module_from_spec(spec)
spec.loader.exec_module(resolver)


class Response:
    headers = {}
    def __init__(self, text='', status=200): self.text, self.status_code = text, status


class Session:
    def __init__(self): self.headers, self.calls = {}, []
    def get(self, url, **kwargs):
        self.calls.append(url)
        if 'watch.php' in url: return Response(status=404)
        if 'thedaddy.pk' in url: raise resolver._requests.exceptions.ConnectionError('fixture DNS failure')
        if '/cast/' in url: return Response('<iframe src="https://fixture.invalid/player">')
        if url.endswith('/player'): return Response('const SRC = "https://fixture.invalid/live.m3u8";')
        if url.endswith('.m3u8'): return Response('#EXTM3U\n#EXTINF:5,\nsegment.ts')
        return Response(status=404)


class ResolverTest(unittest.TestCase):
    def test_shared_module_is_identical(self):
        self.assertEqual((ENGINE / 'daddy_resolver.py').read_bytes(),
                         (ROOT.parent / 'Kodi/platformcode/daddy_resolver.py').read_bytes())

    def test_public_page_resolves_and_dns_failure_skips_repeated_paths(self):
        session = Session()
        resolver._PREFERRED_ROUTE.clear()
        with patch.object(resolver.requests, 'Session', return_value=session), \
             patch.object(resolver, '_validate_stream_video', return_value=True):
            result = resolver.resolve('881')
        self.assertEqual('https://fixture.invalid/live.m3u8', result[0])
        self.assertEqual('https://fixture.invalid/', result[1]['Referer'])
        self.assertEqual('https://fixture.invalid', result[1]['Origin'])
        self.assertEqual(resolver._DADDY_UA, result[1]['User-Agent'])
        self.assertEqual(1, sum('thedaddy.pk' in url for url in session.calls))

    def test_invalid_identifier_never_uses_network(self):
        with patch.object(resolver.requests, 'Session') as session:
            self.assertIsNone(resolver.resolve('../secret'))
            session.assert_not_called()

    def test_verified_headers_reach_the_player_unchanged(self):
        class Item:
            def __init__(self, **kwargs): self.props = {}
            def setProperty(self, k, v): self.props[k] = v
            def setLabel(self, *args): pass
            def setContentLookup(self, *args): pass
            def setMimeType(self, *args): pass
            def setArt(self, *args): pass
        package = types.ModuleType('platformcode')
        package.live_profiles = types.SimpleNamespace(profile=lambda kind: None)
        tree = ast.parse((ENGINE / 'sportchannels.py').read_text(encoding='utf-8-sig'))
        function = next(node for node in tree.body if isinstance(node, ast.FunctionDef) and node.name == '_hls_listitem')
        scope = dict(xbmcgui=types.SimpleNamespace(ListItem=Item), _NOWTV_UA='old-UA', urlencode=urlencode, urlparse=urlparse)
        exec(compile(ast.Module(body=[function], type_ignores=[]), '<HLS headers>', 'exec'), scope)
        headers = {'User-Agent': 'verified-UA', 'Referer': 'https://fixture.invalid/', 'Origin': 'https://fixture.invalid'}
        with patch.dict(sys.modules, {'platformcode': package}):
            item = scope['_hls_listitem']('https://fixture.invalid/live.m3u8', 'Sky Uno', {}, headers=headers)
        sent = parse_qs(item.props['inputstream.adaptive.stream_headers'])
        for key, value in headers.items(): self.assertEqual([value], sent[key])


if __name__ == '__main__': unittest.main()
