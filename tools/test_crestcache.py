import hashlib
import json
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / 'app/src/main/python/engine'))
from platformcode import crestcache as cache


class CrestTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = folder.name
        self.key = 'a' * 24
        self.name = hashlib.sha256(b'crest').hexdigest() + '.png'
        self.index = json.dumps({self.key: self.name}).encode()
        cache._index = None
        cache._retry = 0

    def test_no_network_while_rendering_and_disk_cache_after_restart(self):
        with patch.object(cache, '_read', side_effect=[self.index, b'crest']) as read:
            cache.refresh(self.folder)
            self.assertFalse(cache.lookup(self.folder, self.key))
            self.assertEqual(read.call_count, 1)
            path = cache.lookup(self.folder, self.key, True)
            self.assertEqual(Path(path).read_bytes(), b'crest')
            cache._index = None
            cache.refresh(self.folder)
            self.assertEqual(cache.lookup(self.folder, self.key, True), path)
            self.assertEqual(read.call_count, 2)

    def test_corrupt_image_never_becomes_visible(self):
        with patch.object(cache, '_read', side_effect=[self.index, b'wrong']):
            cache.refresh(self.folder)
            self.assertFalse(cache.lookup(self.folder, self.key, True))
            self.assertFalse(cache.lookup(self.folder, self.key))

    def test_invalid_update_keeps_previous_catalogue(self):
        with patch.object(cache, '_read', side_effect=[self.index, json.dumps({self.key:'../other'}), OSError()]):
            cache.refresh(self.folder)
            for _ in range(2):
                cache._retry = 0
                cache.refresh(self.folder)
                self.assertEqual(cache._index[self.key], self.name)


if __name__ == '__main__':
    unittest.main()
