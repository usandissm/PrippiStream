"""Offline approval contract tests; no real devices or dashboard requests."""
import importlib.util
import io
import json
from pathlib import Path
import sys
import tempfile
import types
import unittest
from unittest.mock import patch
from urllib.error import HTTPError

ROOT = Path(__file__).resolve().parents[1]


def load(name):
    spec = importlib.util.spec_from_file_location('platformcode.' + name, ROOT / 'platformcode' / (name + '.py'))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


class Opener:
    def __init__(self, reply):
        self.reply, self.calls = reply, []
    def open(self, request, timeout):
        self.calls.append(request)
        result = self.reply(request)
        if isinstance(result, int):
            raise HTTPError(request.full_url, result, 'fixture', {}, None)
        return io.BytesIO(json.dumps(result).encode())


class AccessTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.path = Path(self.temp.name)
        self.access = load('live_device_access')
        self.access.data_path = lambda: self.path
        self.catalog = load('live_catalog')
        package = types.ModuleType('platformcode')
        package.live_device_access = self.access
        package.live_proof = load('live_proof')
        self.patch = patch.dict(sys.modules, {'platformcode': package,
            'platformcode.live_device_access': self.access, 'platformcode.live_proof': package.live_proof})
        self.patch.start()
        self.addCleanup(self.patch.stop)
        self.payload = {'version': 1, 'rules': {}, 'channels': [], 'updated': 'fixture'}
    def write(self, name, token):
        (self.path / name).write_text(token, encoding='ascii')

    def test_bound_device_does_not_downgrade_to_shared_access(self):
        self.write('live-device.token', 'A' * 43)
        self.write('live-catalog.token', 'B' * 43)
        self.assertEqual(self.access.catalog_tokens(), ['A' * 43])

    def test_installation_proof_retry_and_binding(self):
        import hashlib, hmac
        token = 'A' * 43
        self.write('live-device.token', token)
        opener = Opener(lambda req: self.payload if req.get_header('X-prippi-enroll') else 428)
        with patch.object(self.catalog,'build_opener',return_value=opener):
            self.catalog.refresh(reserved=True)
        first, retry = opener.calls
        self.assertNotEqual(first.get_header('X-prippi-nonce'),retry.get_header('X-prippi-nonce'))
        self.assertTrue(retry.full_url.endswith('/v2/catalog'))
        secret = bytes.fromhex(retry.get_header('X-prippi-enroll'))
        text = '\n'.join(['GET','/v2/catalog',hashlib.sha256(token.encode()).hexdigest(),
                         retry.get_header('X-prippi-time'),retry.get_header('X-prippi-nonce'),
                         hashlib.sha256(b'').hexdigest()])
        self.assertEqual(hmac.new(secret,text.encode(),hashlib.sha256).hexdigest(),
                         retry.get_header('X-prippi-proof'))

    def test_request_creates_private_identity_and_retries_reuse_it(self):
        opener = Opener(lambda req: {'state': 'pending', 'hint': 'ABCDEF'})
        self.assertEqual('not_requested', self.access.communicate(opener=opener)['state'])
        self.assertEqual([], opener.calls)
        self.access.communicate(request=True, opener=opener)
        saved = self.access.token_at('live-device.pending.token')
        self.assertEqual(43, len(saved))
        self.access.communicate(request=True, opener=opener)
        self.assertEqual(saved, self.access.token_at('live-device.pending.token'))
        self.assertTrue(json.loads(opener.calls[0].data)['label'].startswith('Kodi'))
        self.assertEqual('', self.access.playback_token())

    def test_approved_catalogue_promotes_identity_for_playback(self):
        self.write('live-device.pending.token', 'A' * 43)
        with patch.object(self.catalog, 'build_opener', return_value=Opener(lambda req: self.payload)):
            self.catalog.refresh(reserved=True)
        self.assertEqual('A' * 43, self.access.playback_token())
        self.assertFalse((self.path / 'live-device.pending.token').exists())

    def test_pending_request_does_not_break_existing_legacy_access(self):
        self.write('live-device.pending.token', 'A' * 43)
        self.write('live-catalog.token', 'B' * 43)
        self.write('live-play.token', 'C' * 43)
        opener = Opener(lambda req: 401 if req.get_header('Authorization') == 'Bearer ' + 'A' * 43 else self.payload)
        with patch.object(self.catalog, 'build_opener', return_value=opener):
            self.catalog.refresh(reserved=True)
        self.assertEqual(2, len(opener.calls))
        self.assertEqual('C' * 43, self.access.playback_token())
        self.assertTrue((self.path / 'live-device.pending.token').exists())
        self.assertEqual('fixture', self.catalog.revision())

    def test_invalid_catalogue_never_activates_pending_identity(self):
        self.write('live-device.pending.token', 'A' * 43)
        with patch.object(self.catalog, 'build_opener', return_value=Opener(lambda req: {'version': 9, 'rules': {}})):
            self.catalog.refresh(reserved=True)
        self.assertEqual('', self.access.playback_token())
        self.assertTrue((self.path / 'live-device.pending.token').exists())

    def test_revoked_catalogue_clears_stale_rows(self):
        self.write('live-device.token', 'A' * 43)
        self.catalog.STATE.update(channels=[{'title': 'old'}], received=1)
        with patch.object(self.catalog, 'build_opener', return_value=Opener(lambda req: 401)):
            self.catalog.refresh(reserved=True)
        self.assertEqual([], self.catalog.STATE['channels'])
        self.assertEqual(0, self.catalog.STATE['received'])

    def test_network_failure_preserves_existing_configuration(self):
        self.write('live-device.token', 'B' * 43)
        self.write('live-device.pending.token', 'A' * 43)
        opener = Opener(lambda req: 503)
        with self.assertRaises(HTTPError):
            self.access.communicate(request=True, opener=opener)
        self.assertEqual('B' * 43, self.access.playback_token())
        self.assertEqual('A' * 43, self.access.token_at('live-device.pending.token'))

    def test_rate_limit_is_safe_and_does_not_regenerate_requests(self):
        opener = Opener(lambda req: 429)
        self.assertEqual('busy', self.access.communicate(request=True, opener=opener)['state'])
        saved = self.access.token_at('live-device.pending.token')
        self.access.communicate(request=True, opener=opener)
        self.assertEqual(saved, self.access.token_at('live-device.pending.token'))


if __name__ == '__main__':
    unittest.main()
