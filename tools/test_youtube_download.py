"""Network-free regressions for the YouTube mobile format picker."""
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / 'app/src/main/python'))
import youtube_download as yt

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


if __name__ == '__main__':
    unittest.main()
