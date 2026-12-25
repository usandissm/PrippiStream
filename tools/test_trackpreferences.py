"""Verify shared Kodi track choices without Kodi or a media source."""
from pathlib import Path
import json
import sys
import tempfile
import threading
from types import SimpleNamespace
import unittest
from unittest.mock import Mock, patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from platformcode import trackpreferences as tracks


def episode(season, number):
    return SimpleNamespace(contentType='episode', contentSerieName='La Serie',
                           infoLabels={}, channel='streamingcommunity',
                           url='https://example.invalid/it/iframe/123?s=%d&e=%d' % (season, number))


class TrackPreferencesTest(unittest.TestCase):
    def test_across_seasons_and_legacy_downloads_in_both_directions(self):
        online = tracks.identity(episode(1, 5))
        following = tracks.identity(episode(2, 1))
        old_download = tracks.download_identity({'type': 'episode', 'show_title': 'La Serie'})
        new_download = tracks.download_identity({'track_identity': list(online)})
        self.assertEqual(online, following)
        self.assertEqual(online, new_download)
        with tempfile.TemporaryDirectory() as folder:
            path = str(Path(folder) / 'prefs.json')
            store = tracks.Store(path)
            store.update(online, {'subtitle': 'off'})
            self.assertEqual('off', store.get(old_download)['subtitle'])
            store.update(old_download, {'audio': {'language': 'en'}})
            self.assertEqual({'subtitle': 'off', 'audio': {'language': 'en'}},
                             tracks.Store(path).get(following))

    def test_shared_title_does_not_merge_two_identified_series(self):
        first = tracks.identity(episode(1, 1))
        second = ('series:sc:999', first[1])
        with tempfile.TemporaryDirectory() as folder:
            store = tracks.Store(str(Path(folder) / 'prefs.json'))
            store.update(first, {'subtitle': 'off'})
            self.assertEqual({}, store.get(second))
            store.update(second, {'audio': {'language': 'it'}})
            self.assertEqual({}, store.get(('', first[1])))
            self.assertEqual({'subtitle': 'off'}, store.get(first))

    def test_subtitles_off_and_full_language_win_over_italian_forced(self):
        forced = {'language': 'ita', 'name': 'Italiano Forzato', 'index': 1}
        full = {'language': 'it', 'name': 'Italiano', 'index': 5}
        player = Mock()
        tracks.apply(player, {'subtitle': 'off'}, {'subtitles': [forced, full]})
        player.setSubtitleStream.assert_not_called()
        player.showSubtitles.assert_called_once_with(False)
        player.reset_mock()
        tracks.apply(player, {'subtitle': {'language': 'it'}}, {'subtitles': [forced, full]})
        player.setSubtitleStream.assert_called_once_with(5)
        player.reset_mock()
        tracks.apply(player, {}, {'subtitles': [full, forced]})
        player.setSubtitleStream.assert_called_once_with(1)

    def test_current_selection_is_saved_by_description_and_not_index(self):
        selected = tracks.selection({'currentaudiostream': {'language': 'eng', 'channels': 6, 'index': 0},
                                     'subtitleenabled': True,
                                     'currentsubtitle': {'language': 'ita', 'name': 'Italiano'}})
        player = Mock()
        tracks.apply(player, selected, {'audiostreams': [{'language': 'it', 'index': 0},
                                                        {'language': 'en', 'channels': 6, 'index': 2}],
                                        'subtitles': [{'language': 'ita', 'name': 'Italiano', 'index': 7}]})
        player.setAudioStream.assert_called_once_with(2)
        player.setSubtitleStream.assert_called_once_with(7)

    def test_observer_saves_manual_change_but_not_initial_defaults(self):
        it = {'language': 'it', 'index': 0}
        en = {'language': 'en', 'index': 1}
        sub = {'language': 'it', 'index': 0, 'isforced': True}
        initial = {'audiostreams': [it, en], 'currentaudiostream': it,
                   'subtitles': [sub], 'subtitleenabled': True, 'currentsubtitle': sub}
        user_change = dict(initial, currentaudiostream=en, subtitleenabled=False)
        player = Mock()
        for flag in ('av_started', 'playback_failed', 'playback_stopped', 'playback_ended'):
            setattr(player, flag, threading.Event())
        player.av_started.set()
        player.getPlayingFile.return_value = '/download.mkv'
        player.isPlayingVideo.return_value = True
        rpc = Mock(side_effect=[json.dumps({'result': r}) for r in (initial, initial, user_change)])
        monitor = SimpleNamespace(abortRequested=lambda: False,
                                  waitForAbort=Mock(side_effect=[False, False, True]))
        ref = tracks.download_identity({'type': 'episode', 'show_title': 'La Serie'})
        with tempfile.TemporaryDirectory() as folder, patch.dict(sys.modules, {
                'xbmc': SimpleNamespace(executeJSONRPC=rpc, Monitor=lambda: monitor),
                'platformcode.config': SimpleNamespace(get_data_path=lambda: folder)}):
            tracks.watch(player, ref, expected_path='/download.mkv')
            prefs = tracks.Store(str(Path(folder) / 'track_preferences.json')).get(ref)
        self.assertEqual('en', prefs['audio']['language'])
        self.assertEqual('off', prefs['subtitle'])


if __name__ == '__main__':
    unittest.main()
