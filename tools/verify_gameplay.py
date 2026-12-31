#!/usr/bin/env python3
"""Source-defined semantic acceptance scenarios; physical gesture tests remain separate."""
import argparse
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
        result = call(['interact', 'query', '--device', args.device, '--package', package, '--compact', '--format', 'json'], name)
        return result.get('data', result)

    def wait_ready(name, title=None):
        # Activity launch completes before asynchronous bundle loading. Require the real scene owners.
        deadline = time.monotonic() + 90
        attempt = 0
        while True:
            attempt += 1
            snapshot = query(f'{name}-{attempt}')
            nodes = snapshot.get('controls', []) + snapshot.get('content', [])
            owners = {n.get('semanticId') for n in nodes}
            if title and not any(n.get('semanticId') == 'repair.order_panel' and
                                 title in n.get('value', '') for n in nodes):
                if time.monotonic() >= deadline:
                    raise RuntimeError('Selected theme not presented: ' + title)
                time.sleep(.3)
                continue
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
        status = json.loads(subprocess.check_output(
            ['pico-cli', 'emulator', 'status', '--adb-device', args.device, '--format', 'json'], text=True))
        if not status['data'].get('adbOnline'):
            raise RuntimeError('Selected emulator is offline')
        adb = ['adb', '-s', args.device, 'shell']
        paths = subprocess.check_output(adb + ['pm', 'path', package], text=True).splitlines()
        base_apk = next(path.removeprefix('package:') for path in paths if path.endswith('/base.apk'))
        summary['apkSha256'] = subprocess.check_output(adb + ['sha256sum', base_apk], text=True).split()[0]
        summary['device'] = args.device
        call(['accessibility', 'project-audit', '--project', str(root), '--format', 'json'], 'project-audit', False)
        # The snap preview is intentionally absent before diagnosis and after installation.
        # Validate the always-present owners here; validate the full scope in the parts phase.
        contract = json.loads((root / '.pico/accessibility/contract.json').read_text())
        def expected_owners(theme, parts):
            probes = {'radio': {'cover', 'dial'}, 'radio_contact': {'cover', 'dial'},
                      'reel': {'handle', 'load'}}.get(theme, set())
            ids = []
            for component in contract['components']:
                semantic = component['semanticId']
                if semantic == 'repair.snap_preview' and not parts:
                    continue
                if semantic.startswith('repair.probe.') and semantic.rsplit('.', 1)[1] not in probes:
                    continue
                ids.append(component['contractId'])
            return ','.join(ids)

        permanent = expected_owners(None, False)
        baseline = call(['accessibility', 'runtime-audit', '--project', str(root), '--device', args.device, '--package', package,
                         '--scenario', 'permanent-owners', '--components', permanent, '--format', 'json'], 'runtime-audit')
        if not baseline.get('data', {}).get('passed'):
            raise RuntimeError('Runtime audit must pass before gameplay actions')
        orders = [
            ('radio', '红线那一台', 50, ['压住后盖', '转动调谐钮'], '一字不落'),
            ('radio_contact', '松手就静音', 40, ['转动调谐钮', '压住后盖'], '把鱼筐端上了秤'),
            ('reel', '吃力才打滑', 60, ['空摇手柄', '挂载拉线'], '负载下线杯稳稳收线'),
            ('lamp', '暖灯重亮', 70, [], '台灯恢复温暖灯光'),
            ('clock', '滴答归时', 30, [], '时钟重新准确走时'),
        ]
        for theme_id, title, target, probes, result_phrase in orders:
            start = query(theme_id + '-before')
            controls = start.get('controls', [])
            if any(c.get('name') == title for c in controls):
                act(theme_id + '-select', text=title)
            ready_theme = wait_ready(theme_id + '-ready', title)
            if any(n.get('name') == '重新开始' for n in ready_theme.get('controls', [])):
                act(theme_id + '-restart', text='重新开始')
            verify(query(theme_id + '-initial'), '诊断故障')
            capture(theme_id + '-diagnostic')
            if probes:
                act(theme_id + '-premature-diagnosis', 'repair.test')
                verify(query(theme_id + '-incomplete-evidence'), '还需要检查')
            for index, probe in enumerate(probes):
                probe_ids = {'压住后盖': 'cover', '转动调谐钮': 'dial', '空摇手柄': 'handle', '挂载拉线': 'load'}
                act(f'{theme_id}-probe-{index + 1}', 'repair.probe.' + probe_ids[probe])
            act(theme_id + '-diagnose', 'repair.test')
            verify(query(theme_id + '-diagnosed'), '挑选零件')
            full_audit = call(['accessibility', 'runtime-audit', '--project', str(root), '--device', args.device,
                              '--package', package, '--scenario', theme_id + '-parts', '--components', expected_owners(theme_id, True),
                              '--format', 'json'], theme_id + '-parts-audit')
            if not full_audit.get('data', {}).get('passed'):
                raise RuntimeError('Active owners, including snap preview and selected probes, must pass in parts phase')
            act(theme_id + '-wrong-part', 'repair.part.wrong_a')
            wrong = query(theme_id + '-wrong-part-state')
            wrong_evidence = {'radio': '电源灯没有变化', 'radio_contact': '指针能顺着旋钮', 'reel': '只有加上负载'}
            verify(wrong, wrong_evidence.get(theme_id, '不匹配'))
            verify(wrong, '挑选零件')
            capture(theme_id + '-wrong-part')
            act(theme_id + '-pick', 'repair.part.correct')
            verify(query(theme_id + '-picked'), '安装零件')
            act(theme_id + '-install', 'repair.socket', '安装当前正确零件')
            verify(query(theme_id + '-installed'), '校准与测试')
            def test_order(suffix):
                if theme_id == 'reel':
                    act(theme_id + suffix, 'repair.probe.load')
                else:
                    act(theme_id + suffix, 'repair.test')

            test_order('-off-target-test')
            verify(query(theme_id + '-failed-test'), '再加一点预紧力' if theme_id == 'reel' else '尚未进入目标范围')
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
            test_order('-test')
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
        verify(restored, '5 / 5')
        summary['passed'] = True
    except Exception as error:
        summary['error'] = str(error)
    finally:
        summary['receiptCount'] = len(receipts)
        (args.output / 'summary.json').write_text(json.dumps(summary, ensure_ascii=False, indent=2) + '\n')
        print(json.dumps(summary, ensure_ascii=False, indent=2))
    return 0 if summary['passed'] else 1


if __name__ == '__main__':
    raise SystemExit(main())
