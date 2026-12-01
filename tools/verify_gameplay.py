#!/usr/bin/env python3
"""Source-defined semantic acceptance scenarios; physical gesture tests remain separate."""
import argparse
import hashlib
import json
import subprocess
import time
from pathlib import Path


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--device', default='emulator-5554')
    parser.add_argument('--output', type=Path, required=True)
    parser.add_argument('--capture', action='store_true', help='Capture the integrated panel and scene in review states')
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[1]
    args.output.mkdir(parents=True, exist_ok=False)
    package = 'com.pico.spatial.repairworkshop'
    receipts = []

    def call(argv, name, device_gate=True):
        if device_gate:
            status = json.loads(subprocess.check_output(['pico-cli', 'emulator', 'status', '--adb-device', args.device, '--format', 'json'], text=True))
            if not status.get('data', {}).get('adbOnline'):
                raise RuntimeError('Selected emulator is offline; no operation dispatched')
        started = time.monotonic()
        started_at = time.time()
        proc = subprocess.run(['pico-cli'] + argv, cwd=root, capture_output=True, text=True, timeout=90)
        result = json.loads(proc.stdout)
        receipts.append({'name': name, 'arguments': argv, 'startedAtUnix': started_at,
                         'finishedAtUnix': time.time(), 'elapsedSeconds': time.monotonic() - started,
                         'exitCode': proc.returncode, 'result': result})
        (args.output / f'{len(receipts):03d}-{name}.json').write_text(json.dumps(receipts[-1], ensure_ascii=False, indent=2) + '\n')
        if proc.returncode != 0 or result.get('tool_status') == 'FAILED':
            raise RuntimeError(f'{name}: {result}')
        return result

    def query(name):
        return call(['interact', 'query', '--device', args.device, '--package', package, '--compact', '--format', 'json'], name)

    def wait_ready(name):
        # Activity launch completes before asynchronous bundle loading. Require the real scene owners.
        deadline = time.monotonic() + 20
        attempt = 0
        while True:
            attempt += 1
            snapshot = query(f'{name}-{attempt}')
            owners = {n.get('semanticId') for n in snapshot.get('controls', []) + snapshot.get('content', [])}
            if {'repair.item', 'repair.order_panel', 'repair.part.correct', 'repair.calibration'} <= owners:
                return snapshot
            if time.monotonic() >= deadline:
                raise RuntimeError('Application scene did not become ready after launch')
            time.sleep(.3)

    def act(name, semantic_id=None, key='click', text=None):
        selector = ['--semantic-id', semantic_id] if semantic_id else ['--text', text, '--role', 'Button']
        result = call(['interact', 'act', '--device', args.device, '--package', package] + selector +
                      ['--action', key, '--arguments', '{}', '--refresh', 'auto', '--compact', '--format', 'json'], name)
        if not result.get('performed', result.get('data', {}).get('performed', False)):
            raise RuntimeError(f'{name}: action not performed')

    def verify(snapshot, phrase):
        text = json.dumps(snapshot, ensure_ascii=False)
        if phrase not in text:
            raise AssertionError('Expected public state: ' + phrase)

    def capture(name):
        if args.capture:
            call(['capture', 'screenshot', '--device', args.device, '--spatial', '--size', '1920x1080',
                  '--out', str(args.output.resolve() / (name + '.png')), '--format', 'json'], name + '-screenshot')

    summary = {'scope': 'semantic-current-step-actions', 'physicalGesturesVerified': False, 'passed': False, 'themes': []}
    try:
        call(['accessibility', 'project-audit', '--project', str(root), '--format', 'json'], 'project-audit', False)
        # The snap preview is intentionally absent before diagnosis and after installation.
        # Validate the always-present owners here; validate the full scope in the parts phase.
        contract = json.loads((root / '.pico/accessibility/contract.json').read_text())
        permanent = ','.join(c['contractId'] for c in contract['components'] if c['semanticId'] != 'repair.snap_preview')
        all_owners = ','.join(c['contractId'] for c in contract['components'])
        baseline = call(['accessibility', 'runtime-audit', '--project', str(root), '--device', args.device, '--package', package,
                         '--scenario', 'permanent-owners', '--components', permanent, '--format', 'json'], 'runtime-audit')
        if not baseline.get('data', {}).get('passed'):
            raise RuntimeError('Runtime audit must pass before gameplay actions')
        for theme_id, title, target, result_phrase in [('radio', '调频复活', 50, '收音机维修完成'),
                                                       ('lamp', '暖灯重亮', 70, '台灯恢复温暖灯光'),
                                                       ('clock', '滴答归时', 30, '时钟重新准确走时')]:
            start = query(theme_id + '-before')
            controls = start.get('controls', [])
            if any(c.get('name') == title for c in controls):
                act(theme_id + '-select', text=title)
            act(theme_id + '-restart', text='重新开始')
            verify(query(theme_id + '-initial'), '诊断故障')
            capture(theme_id + '-diagnostic')
            act(theme_id + '-diagnose', 'repair.test')
            verify(query(theme_id + '-diagnosed'), '挑选零件')
            full_audit = call(['accessibility', 'runtime-audit', '--project', str(root), '--device', args.device,
                              '--package', package, '--scenario', theme_id + '-parts', '--components', all_owners,
                              '--format', 'json'], theme_id + '-parts-audit')
            if not full_audit.get('data', {}).get('passed'):
                raise RuntimeError('All ten owners, including snap preview, must pass in parts phase')
            act(theme_id + '-wrong-part', 'repair.part.wrong_a')
            wrong = query(theme_id + '-wrong-part-state')
            verify(wrong, '不匹配')
            verify(wrong, '挑选零件')
            capture(theme_id + '-wrong-part')
            act(theme_id + '-pick', 'repair.part.correct')
            verify(query(theme_id + '-picked'), '安装零件')
            act(theme_id + '-install', 'repair.socket', '安装当前正确零件')
            verify(query(theme_id + '-installed'), '校准与测试')
            act(theme_id + '-off-target-test', 'repair.test')
            verify(query(theme_id + '-failed-test'), '尚未进入目标范围')
            capture(theme_id + '-tuning')
            increases = [{'semanticId': 'repair.calibration', 'action': '增加校准值', 'arguments': {}}
                         for _ in range(target // 5)]
            call(['interact', 'batch', '--device', args.device, '--package', package,
                  '--actions', json.dumps(increases), '--reuse-targets', '--refresh', 'never',
                  '--compact', '--format', 'json'], theme_id + '-calibrate')
            # Stability is an app-owned monotonic observation, not a real-time reaction deadline.
            time.sleep(1.0)
            ready = query(theme_id + '-stable')
            verify(ready, '800 / 800')
            act(theme_id + '-test', 'repair.test')
            completed = query(theme_id + '-completed')
            verify(completed, result_phrase)
            verify(completed, '维修完成')
            capture(theme_id + '-completed')
            print(theme_id + ': normal/error/reset paths passed', flush=True)
            summary['themes'].append({'id': theme_id, 'passed': True})
        call(['app', 'stop', package, '--device', args.device, '--format', 'json'], 'stop-for-restore')
        call(['app', 'launch', package, '--device', args.device, '--format', 'json'], 'relaunch-for-restore')
        restored = wait_ready('restored')
        verify(restored, '维修完成')
        verify(restored, '3 / 3')
        summary['passed'] = True
    except Exception as error:
        summary['error'] = str(error)
    finally:
        apk = root / 'app/build/outputs/apk/debug/app-debug.apk'
        summary['apkSha256'] = hashlib.sha256(apk.read_bytes()).hexdigest()
        summary['receiptCount'] = len(receipts)
        (args.output / 'summary.json').write_text(json.dumps(summary, ensure_ascii=False, indent=2) + '\n')
        print(json.dumps(summary, ensure_ascii=False, indent=2))
    return 0 if summary['passed'] else 1


if __name__ == '__main__':
    raise SystemExit(main())
