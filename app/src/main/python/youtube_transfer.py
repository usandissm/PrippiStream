"""Transfer one or two YouTube MP4 tracks without blocking the normal queue."""
import concurrent.futures
import os
import re
import ssl
import threading
import time
from urllib.request import Request, urlopen


class Cancelled(Exception):
    pass


def _transfer(track, target, progress, cancelled, completed):
    if cancelled():
        raise Cancelled()
    if target in completed:
        size = os.path.getsize(target)
        progress(size, size)
        return target

    import certifi
    offset = os.path.getsize(target) if os.path.isfile(target) else 0
    request = Request(track['url'], headers={k: v for k, v in track['headers'].items()
                      if k.lower() not in ('range', 'accept-encoding')})
    request.add_header('Accept-Encoding', 'identity')
    if offset:
        request.add_header('Range', 'bytes=%d-' % offset)
    with urlopen(request, timeout=15, context=ssl.create_default_context(cafile=certifi.where())) as response:
        length = int(response.headers.get('Content-Length') or 0)
        if offset and response.status == 206:
            match = re.fullmatch(r'bytes (\d+)-(\d+)/(\d+)', response.headers.get('Content-Range') or '')
            if not match or int(match[1]) != offset or int(match[2]) + 1 != int(match[3]):
                raise OSError('Intervallo di ripresa YouTube non valido')
            total = int(match[3])
        elif response.status == 200:
            offset = 0
            total = length or track['size']
        else:
            raise OSError('Risposta YouTube non valida')
        progress(offset, total)
        with open(target, 'ab' if offset else 'wb', buffering=256 * 1024) as output:
            while not cancelled():
                data = response.read1(256 * 1024)
                if not data:
                    break
                output.write(data)
                offset += len(data)
                progress(offset, total)
            if cancelled():
                raise Cancelled()
        if not offset or (total and offset != total):
            raise OSError('Traccia YouTube incompleta')
    progress(offset, offset)
    completed.add(target)
    return target


def download(source, work, update, cancel, completed):
    tracks = {'video': source}
    if source['audio']:
        tracks['audio'] = source['audio']
    stopped = threading.Event()
    lock = threading.Lock()
    states = {name: (0, track['size']) for name, track in tracks.items()}
    last = -1.0

    def run(name, track):
        track_id = re.sub(r'[^A-Za-z0-9_-]', '', track['format_id'])
        target = os.path.join(work, name + '-' + track_id + '.mp4')

        def progress(done, total):
            nonlocal last
            with lock:
                states[name] = (done, total)
                now = time.monotonic()
                if last < 0 or now - last >= .5:
                    last = now
                    emit()

        return _transfer(track, target, progress, lambda: cancel.is_set() or stopped.is_set(), completed)

    def emit():
        written = sum(done for done, _ in states.values())
        expected = sum(total for _, total in states.values()) if all(total for _, total in states.values()) else 0
        update(written, expected)

    if len(tracks) == 1:
        video = run('video', source)
        emit()
        return video, None
    with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool:
        futures = {name: pool.submit(run, name, track) for name, track in tracks.items()}
        done, _ = concurrent.futures.wait(futures.values(), return_when=concurrent.futures.FIRST_EXCEPTION)
        errors = [future.exception() for future in done if future.exception() is not None]
        if errors:
            stopped.set()
            raise next((error for error in errors if not isinstance(error, Cancelled)), errors[0])
        emit()
        return futures['video'].result(), futures['audio'].result()
