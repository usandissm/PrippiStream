#!/usr/bin/env python3
"""Contract test for the bounded low-power Home archive pipeline."""

import pathlib
import sys
import threading
import time
import unittest
from unittest.mock import patch


ROOT = pathlib.Path(__file__).resolve().parent.parent
PYTHON_ROOT = ROOT / "app" / "src" / "main" / "python"
sys.path.insert(0, str(PYTHON_ROOT))

import bridge  # noqa: E402


class LowPowerHomePipelineTest(unittest.TestCase):
    def test_partial_refresh_replaces_existing_cards_and_keeps_other_rows(self):
        old = [('Trending', ['vecchia']), ('Top10', ['ancora valida']), ('Azione', ['film'])]
        fresh = [('trending', ['nuova']), ('Top10', []), ('Commedia', ['titolo'])]
        result = bridge._merge_home_rows(old, fresh)
        self.assertEqual([('trending', ['nuova']), old[1], old[2], fresh[2]], result)
        self.assertEqual(bridge._home_row_id('Trending'), bridge._home_row_id('trending'))

    def test_scroll_loads_only_next_tv_batch(self):
        bridge.init()
        from platformcode import prippihome
        host = 'https://example.invalid'
        state = dict(bridge._HOME_STATE, host=host, sc_rows=[('Top10', ['old'])],
                     homepage={'props': {'genres': [{'id': 42, 'name': 'Azione'}]}},
                     loading=True, archive_cursor=0, anime_loading=False)
        with patch.object(bridge, '_HOME_STATE', state), patch.object(bridge, '_APP_TELEVISION', True), \
                patch.object(prippihome, '_fetch_main_rows', return_value=(
                    [('Top10', ['new'])], host, None)) as main, \
                patch.object(prippihome, '_fetch_archive_rows', side_effect=[
                    [('I Più Votati — Film', ['movie'])], [('Azione', ['action'])]]) as archive, \
                patch.object(prippihome, '_snapshot_write'):
            bridge._fill_home_background(refresh=True)
            self.assertEqual(state['sc_rows'][0], ('Top10', ['new']))
            self.assertTrue(bridge.home_progress_state()['more'])
            self.assertEqual(archive.call_args.kwargs['max_new_rows'], 4)
            self.assertEqual(archive.call_args.kwargs['max_workers'], 1)
            bridge._fill_home_background(refresh=False)
            self.assertEqual(archive.call_args.kwargs['start_index'], 4)
            self.assertEqual(archive.call_args.kwargs['max_new_rows'], 3)
            self.assertEqual(state['sc_rows'][-1][0], 'Azione')
            self.assertFalse(bridge.home_progress_state()['more'])
            main.assert_called_once()

    def test_archive_fetch_is_serial_and_bounded(self):
        bridge.init()
        from platformcode import prippihome

        original_get_data = prippihome._get_data
        original_build_item = prippihome._build_item
        calls = []
        active = 0
        maximum_active = 0
        lock = threading.Lock()

        def fake_get_data(url):
            nonlocal active, maximum_active
            with lock:
                active += 1
                maximum_active = max(maximum_active, active)
                calls.append(url)
            time.sleep(0.01)
            with lock:
                active -= 1
            return {"props": {"titles": {"data": [{"id": len(calls)}]}}}

        try:
            prippihome._get_data = fake_get_data
            prippihome._build_item = lambda raw, host: object()
            rows = prippihome._fetch_archive_rows(
                "https://example.invalid",
                {},
                0,
                max_workers=1,
                max_new_rows=3,
            )
        finally:
            prippihome._get_data = original_get_data
            prippihome._build_item = original_build_item

        self.assertEqual(3, len(calls))
        self.assertEqual(3, len(rows))
        self.assertEqual(1, maximum_active)


if __name__ == "__main__":
    unittest.main()
