"""Reproduce an early bridge call and check the first engine import's paths."""
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch

PYTHON_ROOT = Path(__file__).resolve().parents[1] / 'app/src/main/python'
sys.path.insert(0, str(PYTHON_ROOT))
import bridge


class AndroidBootstrapTest(unittest.TestCase):
    def test_early_request_cannot_pin_fallback_and_perf_reads_installed_settings(self):
        with patch.object(sys, 'getandroidapilevel', lambda: 34, create=True):
            with self.assertRaisesRegex(RuntimeError, 'non ancora inizializzato'):
                bridge.search_history_json()
            self.assertFalse(bridge._INITED)
            self.assertNotIn('platformcode.config', sys.modules)
            with tempfile.TemporaryDirectory() as folder:
                root = Path(folder)
                runtime = root / 'pydata'
                resources = runtime / 'resources'
                resources.mkdir(parents=True)
                (resources / 'settings.xml').write_text(
                    '<settings><setting id="perf_log" default="true"/></settings>', encoding='utf-8')
                data = root / 'userdata'
                bridge.init(str(runtime), str(data))
                from platformcode import config, perf
                self.assertEqual(Path(config.get_data_path()), data)
                self.assertEqual(Path(config.get_runtime_path()), runtime)
                self.assertTrue(Path(config.changelogFile).is_relative_to(data))
                self.assertTrue(perf.ENABLED)
                bridge.init()
                self.assertEqual(Path(config.get_runtime_path()), runtime)


if __name__ == '__main__':
    unittest.main()
