import unittest
import threading
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime
from unittest.mock import patch
from test_live_events import bridge, c, art
import download_slots as slots
from platformcode import officialfixtures as fixtures

class Mixed(unittest.TestCase):
    def tearDown(self):
        slots._owners.clear()
        bridge.set_setting('app_download_slots', '10')

    def test_limit(self):
        with ThreadPoolExecutor(20) as pool:
            self.assertEqual(10,sum(pool.map(slots.reserve,map(str,range(40)))))
        bridge.set_setting('app_download_slots','2')
        self.assertFalse(slots.reserve('pending'))
        for key in list(slots._owners):slots.release(key)
        self.assertTrue(slots.reserve('p2p'))
        self.assertTrue(slots.reserve('hls'))
        self.assertFalse(slots.reserve('more'))
        slots.release('p2p')
        self.assertTrue(slots.reserve('more'))

    def test_youtube_has_its_own_queue(self):
        from platformcode import download_manager as dm
        bridge.set_setting('app_download_slots', '1')
        self.assertTrue(slots.reserve('torrent'))
        manager = dm.DownloadManager()
        seen = {'standard': threading.Event(), 'yt': threading.Event()}
        def run(job):
            seen[job['key']].set()
        with patch.object(manager, '_run_job', run), patch.object(dm.downloads_db,'get',return_value={'status':'queued'}):
            manager._ensure_workers()
            manager._q.put({'key':'standard'})
            manager._yt.put({'key':'yt'})
            self.assertTrue(seen['yt'].wait(2))
            self.assertFalse(seen['standard'].is_set())
            slots.release('torrent')
            self.assertTrue(seen['standard'].wait(2))
            manager._q.join()
            manager._yt.join()
            self.assertFalse(slots._owners)

    def test_calendar(self):
        row=dict(home='Inter',away='Bologna',league='Italia. Serie A',id='a:1',
                 start='2026-12-23T19:00:00Z',state='pre')
        doc=dict(version=1,events=[row],updated=100)
        event=fixtures.parse(doc,101)[0]
        self.assertEqual('20:00',event['time'])
        self.assertFalse(fixtures.parse(doc,25000))
        now=datetime(2026,12,23,19)
        self.assertIn('Sorgente non disponibile',art.event_status(event,now=now))
        old=dict(teams=event['teams'],league=event['league'],time=event['time'],
                 sources=[dict(kind='hls',url='https://example.invalid')])
        merged=c.merge([old],[event],now=now)
        self.assertEqual(1,len(merged))
        self.assertFalse(merged[0]['sources'])
        row['start']='2026-07-23T19:00:00Z'
        self.assertEqual('21:00',fixtures.parse(doc,101)[0]['time'])

if __name__=='__main__':unittest.main()
