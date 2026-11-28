"""Publish the locally tested signed APK. Credentials stay in Git's credential helper."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess
import urllib.error
import urllib.request

ROOT = Path(__file__).resolve().parents[1]
REPO = 'usandissm/PrippiStream'


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--version', required=True)
    parser.add_argument('--commit', required=True)
    parser.add_argument('--apk', type=Path, required=True)
    args = parser.parse_args()
    tag = 'v' + args.version
    notes = (ROOT / 'releases' / (args.version + '.txt')).read_text(encoding='utf8')
    token = os.environ.get('GH_TOKEN') or os.environ.get('GITHUB_TOKEN')
    if not token:
        env = dict(os.environ, GIT_TERMINAL_PROMPT='0', GCM_INTERACTIVE='never')
        credentials = subprocess.run(['git', '-c', 'credential.interactive=never', 'credential', 'fill'],
            input='protocol=https\nhost=github.com\n\n', text=True,
            capture_output=True, check=True, cwd=ROOT, env=env)
        values = dict(line.split('=', 1) for line in credentials.stdout.splitlines() if '=' in line)
        token = values.get('password')
    if not token:
        raise RuntimeError('GitHub credential unavailable')

    def request(url, method='GET', data=None, binary=False):
        if not url.startswith(('https://api.github.com/', 'https://uploads.github.com/')):
            raise ValueError('Unexpected GitHub API endpoint')
        headers = {'Authorization': 'Bearer ' + token, 'User-Agent': 'PrippiStream-Release',
                   'Accept': 'application/vnd.github+json', 'X-GitHub-Api-Version': '2022-11-28'}
        if data is not None:
            headers['Content-Type'] = 'application/octet-stream' if binary else 'application/json'
            data = data if binary else json.dumps(data).encode()
        req = urllib.request.Request(url, method=method, data=data, headers=headers)
        with urllib.request.urlopen(req, timeout=240) as response:
            return json.load(response)

    base = 'https://api.github.com/repos/' + REPO
    try:
        release = request(base + '/releases/tags/' + tag)
        if not release['draft']:
            raise RuntimeError('Version already public; never replace a published APK silently')
    except urllib.error.HTTPError as exc:
        if exc.code != 404:
            raise
        release = request(base + '/releases', 'POST', dict(tag_name=tag,
            target_commitish=args.commit, name='PrippiStream Android ' + args.version,
            body=notes, draft=True, prerelease=False))
    if release['target_commitish'] != args.commit:
        raise RuntimeError('Existing draft points to a different commit')
    data = args.apk.read_bytes()
    digest = 'sha256:' + hashlib.sha256(data).hexdigest()
    name = 'PrippiStream-' + args.version + '-universal.apk'
    assets = request(base + '/releases/' + str(release['id']) + '/assets')
    asset = next((item for item in assets if item['name'] == name), None)
    if asset is None:
        upload = release['upload_url'].split('{', 1)[0] + '?name=' + name
        asset = request(upload, 'POST', data, binary=True)
    if asset.get('size') != len(data) or asset.get('digest') != digest:
        raise RuntimeError('Uploaded APK size/digest mismatch; draft left unpublished')
    release = request(base + '/releases/' + str(release['id']), 'PATCH',
                      dict(body=notes, draft=False, prerelease=False, make_latest='true'))
    print('Published:', release['html_url'])
    print('APK:', asset['browser_download_url'])
    print('SHA256:', digest.split(':', 1)[1])


if __name__ == '__main__':
    main()
