"""Network-free regressions for the YouTube mobile format picker."""
import sys
import threading
import unittest
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / 'app/src/main/python'))
import youtube_download as yt
import youtube_transfer as transfer

ID = 'eRsGyueVLvQ'


def track(**kwargs):
    return dict({'url': 'https://test.googlevideo.com/videoplayback', 'protocol': 'https',
                 'ext': 'mp4', 'vcodec': 'avc1.abc', 'acodec': 'none'}, **kwargs)


class YoutubeTests(unittest.TestCase):
    def test_only_single_youtube_links(self):
        for link in (f'https://youtu.be/{ID}?si=test', f'https://www.youtube.com/watch?v={ID}&list=ok',
                     f'https://m.youtube.com/shorts/{ID}'):
            self.assertEqual(yt.video_id(link), ID)
        for link in ('https://www.youtube.com/playlist?list=x', f'https://youtube.com.evil.test/watch?v={ID}',
                     f'https://fake@youtube.com/watch?v={ID}', f'http://youtu.be/{ID}',
                     f'https://youtu.be:55/{ID}', 'https://youtu.be/invalid'):
            with self.assertRaises(ValueError):
                yt.video_id(link)

    def test_combined_and_separate_sound(self):
        low = track(height=272, format_note='360p', acodec='mp4a.40.2')
        high = track(height=818, format_note='1080p60')
        audio = track(ext='m4a', vcodec='none', acodec='mp4a.40.2', abr=128)
        self.assertEqual(yt._formats([low, high]), {360: (low, None)})
        self.assertEqual(yt._formats([low, high, audio]), {360: (low, None), 1080: (high, audio)})
        self.assertEqual(yt._formats([track(height=720, acodec='mp4a', has_drm=True),
                                     track(height=480, acodec='mp4a', url='https://invalid.test/video')]), {})

    def test_preview_avoids_second_resolution_unless_stale_or_forced(self):
        link = yt.watch_url(ID)
        formats = {360: (track(acodec='mp4a'), None)}
        with patch.dict(yt._previews, clear=True), patch.object(yt, '_inspect', return_value=({'title': 'QA'}, formats)) as inspect:
            yt.preview_json(link)
            yt.resolve(link, 360)
            self.assertEqual(inspect.call_count, 1)
            yt.resolve(link, 360, fresh=True)
            self.assertEqual(inspect.call_count, 2)
            with patch.object(yt.time, 'monotonic', return_value=yt._previews[ID][0] + yt._PREVIEW_TTL + 1):
                yt.resolve(link, 360)
            self.assertEqual(inspect.call_count, 3)

    def test_audio_and_video_start_together_and_video_resumes(self):
        payloads = {'/video': b'xyz' * 10000, '/audio': b'abc' * 5000}
        both_started = threading.Barrier(2, timeout=3)
        ranges = {}

        class Fixture(BaseHTTPRequestHandler):
            def do_GET(self):
                requested = self.headers.get('Range')
                ranges[self.path] = requested
                both_started.wait()
                body = payloads[self.path]
                start = int(requested[6:-1]) if requested else 0
                self.send_response(206 if requested else 200)
                self.send_header('Content-Length', str(len(body) - start))
                if requested:
                    self.send_header('Content-Range', f'bytes {start}-{len(body)-1}/{len(body)}')
                self.end_headers()
                self.wfile.write(body[start:])

            def log_message(self, *_):
                pass

        with ThreadingHTTPServer(('127.0.0.1', 0), Fixture) as server, TemporaryDirectory() as work:
            thread = threading.Thread(target=server.serve_forever, daemon=True)
            thread.start()
            try:
                def source(name):
                    return dict(url=f'http://127.0.0.1:{server.server_port}/{name}',
                                size=len(payloads['/' + name]), headers={}, format_id=name)
                Path(work, 'video-video.mp4').write_bytes(payloads['/video'][:99])
                progress = []
                video, audio = transfer.download(dict(source('video'), audio=source('audio')), work,
                                                 lambda *state: progress.append(state), threading.Event(), set())
                self.assertEqual(Path(video).read_bytes(), payloads['/video'])
                self.assertEqual(Path(audio).read_bytes(), payloads['/audio'])
                self.assertEqual(ranges, {'/video': 'bytes=99-', '/audio': None})
                self.assertEqual(progress[-1], (45000, 45000))
            finally:
                server.shutdown()
                thread.join()

    def test_cancelled_job_does_not_open_network(self):
        cancel = threading.Event()
        cancel.set()
        source = dict(url='https://test.googlevideo.com/video', headers={}, format_id='v', size=10, audio=None)
        with TemporaryDirectory() as work, patch.object(transfer, 'urlopen') as connect:
            with self.assertRaises(transfer.Cancelled):
                transfer.download(source, work, lambda *_: None, cancel, set())
            connect.assert_not_called()


if __name__ == '__main__':
    unittest.main()
