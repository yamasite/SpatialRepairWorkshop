#!/usr/bin/env python3
"""Check local Vibe Lab build inputs. This cannot prove gameplay or cloud approval."""
import argparse
import hashlib
import json
import math
import re
import subprocess
import shutil
import wave
import zipfile
import xml.etree.ElementTree as ET
from pathlib import Path

import yaml
from PIL import Image


HARBOR_ORDERS = {'radio', 'radio_contact', 'reel', 'lamp', 'clock'}
HARBOR_MODELS = (
    'lan-customer.glb', 'harbor/order_shelf.glb', 'harbor/radio_contact_spring.glb',
    'harbor/reel_chassis.glb', 'harbor/reel_crank.glb', 'harbor/reel_drag_washer.glb',
    'harbor/reel_load_gauge.glb', 'harbor/reel_load_needle.glb',
    'harbor/reel_piston.glb', 'harbor/reel_spool.glb',
)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--project', type=Path, default=Path(__file__).resolve().parents[1])
    parser.add_argument('--apk', type=Path)
    parser.add_argument('--apkanalyzer', default=shutil.which('apkanalyzer'))
    parser.add_argument('--out', type=Path)
    args = parser.parse_args()
    root = args.project.resolve()
    checks = []

    def check(name, passed, detail):
        checks.append({'check': name, 'passed': bool(passed), 'detail': detail})

    config = yaml.safe_load((root / 'vibelab.yaml').read_text())
    app, version, build = (config.get(k, {}) for k in ('app', 'version', 'build'))
    for key, limit in [('name', 50), ('slogan', 80), ('description', 1000)]:
        value = str(app.get(key, '')).strip()
        check('metadata.' + key, 0 < len(value) <= limit, f'{len(value)} characters')
    check('metadata.category', app.get('category') in ('game', 'application'), app.get('category'))
    check('metadata.tags', app.get('tags') == ['vibelab_server_vibe_app_tag_casual_puzzle'], app.get('tags'))
    for key in ('name', 'notes'):
        check('version.' + key, bool(str(version.get(key, '')).strip()), version.get(key))
    check('version.release_format', re.fullmatch(r'V\d+\.\d+\.\d+', str(version.get('name', ''))), version.get('name'))
    module_build = (root / 'app/build.gradle.kts').read_text()
    apk_version = re.search(r'versionName\s*=\s*"([^"]+)"', module_build)
    code = re.search(r'versionCode\s*=\s*(\d+)', module_build)
    check('version.matches_application', apk_version is not None and apk_version.group(1) == str(version.get('name', '')),
          apk_version.group(1) if apk_version else 'Application version unresolved')
    check('version.code', code and int(code.group(1)) > 0, code.group(1) if code else 'Missing version code')
    spec = json.loads((root / 'design/design-spec.json').read_text())
    orders = spec.get('harborChapter', {}).get('orders', [])
    check('orders.chapter', len(orders) == len(HARBOR_ORDERS) and set(orders) == HARBOR_ORDERS, orders)
    repo = str(build.get('repo_url', ''))
    check('github.repository', re.fullmatch(r'https://github\.com/[^/]+/[^/]+(?:\.git)?', repo), repo or 'Missing actual GitHub repository')
    check('github.visibility', build.get('repo_visibility') in ('private', 'public'), build.get('repo_visibility'))
    head = subprocess.run(['git', 'rev-parse', 'HEAD'], cwd=root, text=True, capture_output=True)
    sha = head.stdout.strip()
    check('github.local_commit', head.returncode == 0 and bool(re.fullmatch('[0-9a-f]{40}', sha)), sha)
    dirty = subprocess.run(['git', 'status', '--porcelain'], cwd=root, text=True, capture_output=True)
    check('github.clean_source', dirty.returncode == 0 and not dirty.stdout.strip(), 'Commit all application sources and runtime assets before cloud submission')
    # A local SHA does not prove that the source is present on the remote.
    remote_verified = False
    if re.fullmatch(r'https://github\.com/[^/]+/[^/]+(?:\.git)?', repo):
        try:
            remote = subprocess.run(['git', 'ls-remote', '--exit-code', repo, 'refs/heads/main'], cwd=root, text=True,
                                    capture_output=True, timeout=30)
            remote_verified = remote.returncode == 0 and remote.stdout.split() == [sha, 'refs/heads/main']
        except subprocess.TimeoutExpired:
            pass
    check('github.remote_commit_verified', remote_verified, 'Final local SHA must match the published main branch')

    for path, size, max_bytes in [(app.get('icon'), (1024, 1024), 4_000_000), (app.get('landscape'), (2560, 1440), 5_000_000)]:
        validate_image(root, path, size, max_bytes, check)
    try:
        icon_path = root / str(app.get('icon', ''))
        with Image.open(icon_path) as icon:
            icon.load()
            check('media.icon_jpeg', icon.format == 'JPEG' and icon_path.suffix.lower() in ('.jpg', '.jpeg'),
                  'Upload icon must decode as JPEG and use a JPEG extension')
    except (OSError, ValueError):
        check('media.icon_jpeg', False, 'Upload icon must be a readable JPEG file')
    details = app.get('detail_images', [])
    check('media.detail_count', 4 <= len(details) <= 6, len(details))
    for path in details:
        validate_image(root, path, (2560, 1440), 5_000_000, check)

    settings = (root / 'settings.gradle.kts').read_text()
    check('build.public_repositories', not any(s in settings for s in ('maven.byted.org', 'mavenLocal(', 'credentials')), 'Private/internal repositories must be absent')
    catalog = (root / 'gradle/libs.versions.toml').read_text()
    sdk = re.search(r'spatialBom\s*=\s*"([^"]+)"', catalog)
    check('build.public_sdk', sdk is not None and sdk.group(1) == '6.2.8', sdk.group(1) if sdk else 'Missing BOM; public availability must be checked separately')
    for relative in ('gradlew', 'gradle/wrapper/gradle-wrapper.jar', 'gradle/wrapper/gradle-wrapper.properties'):
        check('wrapper.' + relative, (root / relative).is_file(), relative)
    raw_audio = root / 'app/src/main/res/raw'
    audio_paths = []
    for clip in ('radio_noise', 'radio_clear', 'radio_sweep', 'radio_break', 'radio_lock',
                 'reel_free', 'reel_slip', 'reel_hold', 'lamp_hum', 'lamp_ready',
                 'clock_slow', 'clock_ready', 'repair_success', 'repair_failure', 'switch_click'):
        path = raw_audio / (clip + '.wav')
        audio_paths.append(path)
        try:
            with wave.open(str(path)) as audio:
                valid = audio.getnchannels() in (1, 2) and audio.getsampwidth() == 2 and audio.getnframes() > 0
            check('audio.' + clip, valid, 'Decodable PCM, audibility still requires runtime verification')
        except (OSError, wave.Error) as error:
            check('audio.' + clip, False, str(error))
    cue_file = root / 'app/src/main/java/com/example/spatialrepairworkshop/content/LanVoiceCues.kt'
    cue_source = cue_file.read_text() if cue_file.is_file() else ''
    for name in ('harbor_bulletin', 'lan_radio', 'lan_reel'):
        path = raw_audio / (name + '.m4a')
        audio_paths.append(path)
        try:
            probe = subprocess.run(['ffprobe', '-v', 'error', '-select_streams', 'a:0', '-show_entries',
                                    'stream=codec_name,channels,duration', '-of', 'json', str(path)],
                                   capture_output=True, text=True, timeout=15, check=True)
            track = json.loads(probe.stdout)['streams'][0]
            duration = float(track.get('duration', 0))
            check('audio.' + name, track.get('codec_name') == 'aac' and track.get('channels') == 1 and duration > 0, track)
            if name.startswith('lan_'):
                key = name.removeprefix('lan_') + 'Envelope'
                match = re.search(r'val\s+' + key + r':\s*FloatArray\s*=\s*floatArrayOf\(([^)]*)\)', cue_source)
                values = [float(value.rstrip('f')) for value in match.group(1).replace(' ', '').split(',') if value.strip()] if match else []
                valid = (len(values) == math.ceil(duration * 20) and values[0] == values[-1] == 0 and
                         max(values) > 0 and all(0 <= value <= 1 for value in values))
                check('audio.cues.' + name, valid, {'envelopeSamples': len(values), 'durationSeconds': duration})
        except (OSError, ValueError, KeyError, IndexError, subprocess.SubprocessError):
            check('audio.' + name, False, 'Verify mono AAC with ffprobe and its associated dialogue envelope')
    asset_root = root / 'app/src/main/assets'
    for name in HARBOR_MODELS:
        model = asset_root / name
        check('assets.model.' + name, model.is_file() and model.stat().st_size > 0, name)
    bundles = list(asset_root.glob('*.bundle'))
    check('assets.bundle_count', bool(bundles), len(bundles))
    for path in bundles:
        manifest = path.with_suffix('.scenes.json')
        check('assets.manifest.' + path.name, manifest.is_file(), str(manifest))
    if args.apk:
        apk = args.apk if args.apk.is_absolute() else root / args.apk
        inspect_manifest(apk, args.apkanalyzer, version, code.group(1) if code else '', build, check)
        try:
            with zipfile.ZipFile(apk) as archive:
                entries = [e for e in archive.infolist() if e.filename.endswith('.bundle')]
                check('apk.bundle_packaging', bool(entries) and all(e.compress_type == zipfile.ZIP_STORED for e in entries), [e.filename for e in entries])
                check('apk.unused_template_absent', 'assets/box.usdz' not in archive.namelist(), 'Unused box template must not be packaged')
                for path in bundles:
                    check('apk.bundle_hash.' + path.name, hashlib.sha256(archive.read('assets/' + path.name)).digest() == hashlib.sha256(path.read_bytes()).digest(), 'Packaged bundle matches the source')
                    check('apk.manifest.' + path.name, 'assets/' + path.with_suffix('.scenes.json').name in archive.namelist(), 'Scene manifest is packaged')
                for name in HARBOR_MODELS:
                    entry = 'assets/' + name
                    source = asset_root / name
                    matches = entry in archive.namelist() and source.is_file() and archive.read(entry) == source.read_bytes()
                    check('apk.model.' + name, matches, 'Packaged model matches authored GLB')
                license_name = 'lan-customer-license.txt'
                credits = asset_root / license_name
                check('apk.character_license', 'assets/' + license_name in archive.namelist() and credits.is_file() and
                      archive.read('assets/' + license_name) == credits.read_bytes(), 'Packaged character credits match the source')
                # AAPT2 can shorten res/raw paths in the release package. Compare the payloads.
                audio_hashes = {hashlib.sha256(archive.read(entry)).digest() for entry in archive.namelist()
                                if entry.startswith('res/') and entry.endswith(('.wav', '.m4a'))}
                for path in audio_paths:
                    matches = path.is_file() and hashlib.sha256(path.read_bytes()).digest() in audio_hashes
                    check('apk.audio.' + path.name, matches, 'Packaged audio matches source bytes')
        except (OSError, zipfile.BadZipFile, KeyError) as error:
            check('apk.readable', False, str(error))
    report = {'scope': 'local-release-inputs-only', 'passed': all(c['passed'] for c in checks), 'checks': checks,
              'notCovered': ['five-order runtime gameplay', 'pointer input', 'headset comfort/audio/FPS', 'cloud build', 'review approval']}
    payload = json.dumps(report, ensure_ascii=False, indent=2)
    if args.out:
        args.out.parent.mkdir(parents=True, exist_ok=True)
        args.out.write_text(payload + '\n')
    print(payload)
    return 0 if report['passed'] else 1


def inspect_manifest(apk, analyzer, version, version_code, build, check):
    if not analyzer:
        check('apk.manifest_inspection', False, 'Provide --apkanalyzer from the selected Android SDK')
        return
    try:
        proc = subprocess.run([str(analyzer), 'manifest', 'print', str(apk)], capture_output=True, text=True, timeout=60)
        if proc.returncode != 0:
            check('apk.manifest_inspection', False, 'Manifest printer failed; exit status ' + str(proc.returncode))
            return
        manifest = ET.fromstring(proc.stdout)
        application = manifest.find('application')
        if application is None:
            raise ValueError('Missing application element')
        android = '{http://schemas.android.com/apk/res/android}'
        check('apk.manifest_inspection', True, 'Parsed final APK manifest using Android SDK apkanalyzer')
        check('apk.package', manifest.get('package') == 'com.pico.spatial.repairworkshop', manifest.get('package'))
        actual_version = manifest.get(android + 'versionName')
        check('apk.version', actual_version == str(version.get('name')), actual_version)
        check('apk.version_code', manifest.get(android + 'versionCode') == version_code,
              manifest.get(android + 'versionCode'))
        check('apk.release_flags', all(application.get(android + flag, 'false') == 'false' for flag in ('debuggable', 'testOnly')),
              'Release APK must have debugging and test-only flags disabled')
        metadata = {e.get(android + 'name'): e.get(android + 'value') for e in application.findall('meta-data')}
        mapping = {'handtracking': ('1', 'hand_tracking'), 'pico.swift.feature': ('1', 'body_tracking'),
                   'picovr.software.eye_tracking': ('true', 'eye_tracking'),
                   'picovr.software.face_tracking': ('true', 'expression_simulation'),
                   'enable_vst': ('1', 'mixed_reality'), 'MRCsupport': ('1', 'mixed_reality_capture'),
                   'controller': ('1', 'controller_support')}
        observed = {feature for key, (positive, feature) in mapping.items() if metadata.get(key) == positive}
        selected = set(build.get('features') or [])
        # Avatar cannot be established from this manifest. Fail until a separate proof is supplied.
        check('apk.feature_alignment', selected == (observed or {'none'}),
              {'manifestFeatures': sorted(observed), 'selectedFeatures': sorted(selected)})
        check('apk.backup_disabled', application.get(android + 'allowBackup') == 'false',
              'Local-only progress policy requires allowBackup=false')
        permissions = sorted(e.get(android + 'name', '') for e in manifest.findall('uses-permission'))
        unexpected = [p for p in permissions if p != 'com.pico.spatial.repairworkshop.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION']
        check('apk.permission_scope', not unexpected, {'permissions': permissions, 'unexpected': unexpected})
    except (OSError, subprocess.TimeoutExpired, ET.ParseError, ValueError) as error:
        check('apk.manifest_inspection', False, type(error).__name__)


def validate_image(root, relative, dimensions, max_bytes, check):
    try:
        if not relative or str(relative).startswith('uri:'):
            check('image.' + str(relative), False, 'Expected a locally prepared image for this candidate')
            return
        path = root / relative
        with Image.open(path) as image:
            image.load()
            extension_formats = {'.jpg': 'JPEG', '.jpeg': 'JPEG', '.png': 'PNG'}
            valid = image.size == dimensions and path.stat().st_size <= max_bytes and image.format == extension_formats.get(path.suffix.lower())
            detail = {'dimensions': image.size, 'bytes': path.stat().st_size, 'format': image.format}
        check('image.' + relative, valid, detail)
    except (OSError, ValueError) as error:
        check('image.' + str(relative), False, str(error))


if __name__ == '__main__':
    raise SystemExit(main())
