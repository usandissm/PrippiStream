"""Build a public, image-only mirror. No app data or secrets in this directory."""
import hashlib
import json
import re
import shutil
from pathlib import Path

root = Path(__file__).resolve().parents[1]
src = root / 'app/src/main/assets/pydata/resources/media/event_team_badges'
dest = root / 'build/crests/public'
dest.mkdir(parents=True, exist_ok=True)
index = {}
for path in sorted(src.iterdir()):
    if path.is_symlink() or not re.fullmatch(r'[0-9a-f]{24}\.(png|jpg)', path.name):
        raise ValueError(path.name)
    blob = path.read_bytes()
    ext = next((ext for sig,ext in [(b'\x89PNG\r\n\x1a\n','png'),(b'\xff\xd8\xff','jpg'),
                 (b'GIF87a','gif'),(b'GIF89a','gif')] if blob.startswith(sig)), None)
    if blob.startswith(b'RIFF') and blob[8:12]==b'WEBP':
        ext = 'webp'
    if not ext or len(blob) > 1024**2:
        raise ValueError(path.name)
    name = hashlib.sha256(blob).hexdigest() + '.' + ext
    index[path.stem] = name
    shutil.copyfile(path, dest / name)
if set(p.name for p in dest.iterdir()) - set(index.values()) - {'index.json','_headers'}:
    raise ValueError('Unexpected files: use an empty build/crests/public directory')
(dest / 'index.json').write_text(json.dumps(index, separators=(',', ':')), encoding='ascii')
(dest / '_headers').write_text('/index.json\n  Cache-Control: public, max-age=900\n/*.png\n  Cache-Control: public, max-age=31536000, immutable\n/*.jpg\n  Cache-Control: public, max-age=31536000, immutable\n',encoding='ascii')
print(len(index), 'keys,',len(set(index.values())), 'images')
