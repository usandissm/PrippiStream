"""One admission gate shared by the Android native and Python queues."""
import threading

_lock = threading.Lock()
_owners = set()

def reserve(key):
    from platformcode import config
    try:
        limit = max(1, min(3, int(config.get_setting('app_download_slots', default=3))))
    except (ValueError, TypeError):
        limit = 3
    with _lock:
        if key in _owners or len(_owners) >= limit:
            return False
        _owners.add(key)
        return True

def release(key):
    with _lock:
        _owners.discard(key)
