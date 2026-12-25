"""Overlay reviewed Live files on the previous public package, excluding local work."""
from pathlib import Path
import hashlib
import re
import shutil
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parents[1]
FILES = ['addon.xml', 'changelog.txt', 'channels.json', 'channels/raiplay.py', 'resources/settings.xml', 'specials/setting.py'] + [
    'platformcode/' + name + '.py' for name in ('eventcalendar', 'officialfixtures', 'eventpresentation',
        'tgevents', 'eventresolver', 'eventquality', 'live_proof', 'iptv_pool', 'prippihome', 'sportchannels', 'mediahosting',
        'live_catalog', 'live_iptv_direct_local', 'live_device_access', 'live_profiles', 'managed_live', 'daddy_resolver',
        'trackpreferences', 'download_manager')]


def main():
    version = ET.parse(ROOT / 'addon.xml').getroot().attrib['version']
    source = ROOT / 'docs/plugin.video.prippistream.zip'
    output = ROOT / 'docs/plugin.video.prippistream' / ('plugin.video.prippistream-' + version + '.zip')
    prefix = 'plugin.video.prippistream/'
    replacements = {prefix + name: (ROOT / name).read_bytes() for name in FILES}
    with zipfile.ZipFile(source) as old, zipfile.ZipFile(output, 'w', zipfile.ZIP_DEFLATED, compresslevel=6) as new:
        for info in old.infolist():
            if info.filename not in replacements:
                new.writestr(info, old.read(info.filename))
        for name, body in replacements.items():
            new.writestr(name, body)
    shutil.copyfile(output, source)
    feed = ROOT / 'docs/addons.xml'
    addon = re.sub(r'^<\?xml[^>]*>\s*', '', (ROOT / 'addon.xml').read_text(encoding='utf-8-sig')).strip()
    text, count = re.subn(r'<addon\b(?=[^>]*\bid="plugin\.video\.prippistream")[\s\S]*?</addon>',
                          lambda match: addon, feed.read_text(encoding='utf-8-sig'), count=1)
    if count != 1:
        raise ValueError('Expected exactly one addon feed entry')
    feed.write_text(text, encoding='utf8', newline='\n')
    (ROOT / 'docs/addons.xml.md5').write_text(hashlib.md5(feed.read_bytes()).hexdigest(), encoding='ascii')
    print('Packaged Kodi', version, 'bytes', output.stat().st_size)


if __name__ == '__main__': main()
