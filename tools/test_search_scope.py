"""Contract checks for the explicit Android and Kodi search scopes."""
import ast
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[2]


class SearchScopeTest(unittest.TestCase):
    def test_android_global_search_has_only_official_extras(self):
        source = (ROOT / 'Android/app/src/main/python/bridge.py').read_text(encoding='utf-8')
        tree = ast.parse(source)
        function = next(x for x in tree.body if isinstance(x, ast.FunctionDef) and x.name == 'global_search')
        text = ast.get_source_segment(source, function)
        self.assertIn("channels = ('raiplay', 'mediasetplay', 'la7')", text)
        self.assertNotIn('_onepiece_curate(', text)
        self.assertIn("_app_search_bridge_version', 0) == 8", text)
        self.assertLess(text.index('pool.submit(fetch_official'), text.index('sc.get_data('))

    def test_raiplay_exact_program_is_not_swallowed_by_spinoff(self):
        import re
        path = ROOT / 'Android/app/src/main/python/engine/channels/raiplay.py'
        fn = next(node for node in ast.parse(path.read_text(encoding='utf-8')).body
                  if isinstance(node, ast.FunctionDef) and node.name == 'relevant_search_cards')
        scope = {'re': re}
        exec(compile(ast.Module(body=[fn], type_ignores=[]), str(path), 'exec'), scope)
        cards = [{'titolo': title} for title in ('Belve Crime', 'Le belle estati', 'Belve')]
        self.assertEqual(scope['relevant_search_cards'](cards, 'Belve'), [cards[2], cards[0]])

    def test_kodi_global_search_has_only_official_extras(self):
        source = (ROOT / 'Kodi/platformcode/prippihome.py').read_text(encoding='utf-8-sig')
        tree = ast.parse(source)
        window = next(x for x in tree.body if isinstance(x, ast.ClassDef) and x.name == 'PrippiSearchWindow')
        method = next(x for x in window.body if isinstance(x, ast.FunctionDef) and x.name == '_run_search_thread')
        text = ast.get_source_segment(source, method)
        self.assertIn("_ch.channel not in ('raiplay', 'mediasetplay', 'la7')", text)
        self.assertNotIn('_onepiece_curate(', text)
        self.assertNotIn('_onepiece_groups(', text)
        self.assertIn('sc_official_v1', text)


if __name__ == '__main__':
    unittest.main()
