"""Prepare exact release assets; never includes signing material."""
import argparse
import hashlib
import json
import pathlib
import re
import shutil

parser = argparse.ArgumentParser()
parser.add_argument('--tag', required=True)
args = parser.parse_args()
if not re.fullmatch(r'v[0-9]+\.[0-9]+\.[0-9]+(?:-[0-9A-Za-z.-]+)?', args.tag):
    raise SystemExit('Tag must be vMAJOR.MINOR.PATCH with optional prerelease suffix')
root = pathlib.Path(__file__).resolve().parent.parent
metadata = json.loads((root / 'wear/build/outputs/apk/release/output-metadata.json').read_text())
assert metadata['variantName'] == 'release'
assert metadata['applicationId'] == 'com.Nevkythera.NevBuddyWear'
base_version = re.match(r'v?(\d+\.\d+\.\d+)', args.tag).group(1)
assert metadata['elements'][0]['versionName'] == base_version, 'Tag base version and APK versionName differ'
notes = root / f'docs/releases/{args.tag[1:]}.md'
if not notes.exists():
    notes = root / 'docs/releases' / f'{base_version}.md'
assert notes.exists(), 'Release notes are required'
source = root / 'wear/build/outputs/apk/release/wear-release.apk'
output = root / 'dist'
output.mkdir(exist_ok=True)
name = f'NevBuddy-{args.tag}-release.apk'
shutil.copyfile(source, output / name)
(output / 'SHA256SUMS').write_text(hashlib.sha256(source.read_bytes()).hexdigest() + '  ' + name + '\n')
print('Prepared', name)
