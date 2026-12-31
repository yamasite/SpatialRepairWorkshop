#!/usr/bin/env python3
"""Regression checks using published move/rotate actions and public outcomes."""
import argparse
import hashlib
import json
import re
import subprocess
import time
from pathlib import Path


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--device', default='emulator-5554')
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[1]
    args.output.mkdir(parents=True, exist_ok=False)
    package = 'com.pico.spatial.repairworkshop'
    receipts = []

    def call(argv, name):
        status = json.loads(subprocess.check_output(['pico-cli', 'emulator', 'status', '--adb-device', args.device, '--format', 'json'], text=True))
        if not status.get('data', {}).get('adbOnline'):
            raise RuntimeError('Selected emulator is offline')
        p = subprocess.run(['pico-cli'] + argv + ['--device', args.device, '--format', 'json'], cwd=root,
                           capture_output=True, text=True, timeout=90)
        result = json.loads(p.stdout)
        receipts.append({'name': name, 'argv': argv, 'exitCode': p.returncode, 'result': result})
        (args.output / f'{len(receipts):03d}-{name}.json').write_text(json.dumps(receipts[-1], ensure_ascii=False, indent=2) + '\n')
        if p.returncode or result.get('tool_status') == 'FAILED':
            raise RuntimeError(str(result))
        return result

    def query(name):
        result = call(['interact', 'query', '--package', package, '--compact'], name)
        return result.get('data', result)

    def act(name, semantic=None, key='click', arguments=None, text=None):
        selector = ['--semantic-id', semantic] if semantic else ['--text', text, '--role', 'Button']
        r = call(['interact', 'act', '--package', package] + selector +
                 ['--action', key, '--arguments', json.dumps(arguments or {}), '--refresh', 'auto', '--compact'], name)
        if not r.get('performed', r.get('data', {}).get('performed')):
            raise RuntimeError('Action was not performed: ' + name)

    def lacks(snapshot, semantic, action):
        nodes = snapshot.get('controls', []) + snapshot.get('content', [])
        node = next((n for n in nodes if n.get('semanticId') == semantic), None)
        if node is None or any(a.get('key') == action for a in node.get('actions', [])):
            raise AssertionError(f'{semantic} should be present without {action}')

    def contains(snapshot, phrase):
        if phrase not in json.dumps(snapshot, ensure_ascii=False):
            raise AssertionError('Expected public result: ' + phrase)

    summary = {'passed': False, 'scope': 'semantic-manipulation-guards', 'physicalGesturesVerified': False}
    try:
        before = query('before')
        def journal(snapshot):
            return next((n.get('value', '') for n in snapshot.get('content', []) + snapshot.get('controls', [])
                         if n.get('semanticId') == 'repair.journal'), '')
        if not journal(before).startswith('红线那一台，'):
            act('select-radio', 'repair.order.radio')
            before = query('selected')
        if '，已交付，' in journal(before):
            act('restart-radio', 'repair.order.radio')
        initial = query('diagnostic')
        contains(initial, '红线那一台，诊断，')
        lacks(initial, 'repair.part.correct', 'click')
        lacks(initial, 'repair.socket', '安装当前正确零件')
        lacks(initial, 'repair.calibration', '增加校准值')
        act('press-cover', 'repair.probe.cover')
        act('sweep-dial', 'repair.probe.dial')
        act('diagnose', 'repair.test')
        act('pick', 'repair.part.correct')
        act('wrong-position', 'repair.part.correct', 'move', {'translation': [0.02, 0.0, 0.0]})
        wrong_position = query('wrong-position-state')
        contains(wrong_position, '位置未对齐')
        contains(wrong_position, '红线那一台，安装，')
        act('install', 'repair.socket', '安装当前正确零件')
        tuning = query('tuning')
        lacks(tuning, 'repair.part.correct', 'click')
        lacks(tuning, 'repair.socket', '安装当前正确零件')
        increases = [{'semanticId': 'repair.calibration', 'action': '增加校准值', 'arguments': {}} for _ in range(10)]
        call(['interact', 'batch', '--package', package, '--actions', json.dumps(increases), '--reuse-targets',
              '--refresh', 'never', '--compact'], 'calibrate')
        time.sleep(1.0)
        stable = query('stable-before-rotation')
        contains(stable, '800 / 800')
        # The schema publishes a four-float quaternion. Both non-Y components are nonzero;
        # this manipulation does not change the tabletop control's Y-axis calibration value.
        actions = [
            {'semanticId': 'repair.calibration', 'action': 'rotate', 'arguments': {'rotation': [0.258819, 0.0, 0.0, 0.965926]}},
            {'semanticId': 'repair.test', 'action': 'click', 'arguments': {}},
        ]
        call(['interact', 'batch', '--package', package, '--actions', json.dumps(actions), '--reuse-targets',
              '--refresh', 'never', '--compact'], 'rotate-and-immediate-test')
        guarded = query('guarded-test-result')
        contains(guarded, '频率 50')
        public_text = json.dumps(guarded, ensure_ascii=False)
        if '红线那一台，校准，' in public_text and '控件需要静止' in public_text:
            summary['immediateTest'] = 'rejected as expected'
            time.sleep(1.0)
            act('test-after-dwell', 'repair.test')
            completed = query('completed')
        else:
            # Transport can take longer than the gameplay dwell interval. Measure the
            # actual application timestamps before judging a later successful test.
            log = call(['app', 'logcat', '--package', package, '--tag', 'RepairWorkshop', '--lines', '80'], 'application-timing')
            lines = log.get('lines', log.get('data', {}).get('lines', []))
            ended = [re.search(r'transform-ended at=(\d+) dwell_after=(\d+)', line) for line in lines]
            ended = [m for m in ended if m]
            tests = [re.search(r'test at=(\d+) phase=Tuning value=50(?:\.0)? dwell=(\d+)', line) for line in lines]
            tests = [m for m in tests if m]
            if not ended or not tests:
                raise AssertionError('Missing application transform/test timing; completion is not verified')
            interval = int(tests[-1].group(1)) - int(ended[-1].group(1))
            if int(ended[-1].group(2)) != 0 or interval < 800:
                raise AssertionError('Test completed before a fresh 800 ms dwell')
            contains(guarded, '红线那一台，已交付，')
            summary['transformResetVerified'] = True
            summary['transportIntervalMillis'] = interval
            summary['immediateTest'] = 'not covered by transport; exact clock unit test covers <800 ms'
            completed = guarded
        contains(completed, '红线那一台，已交付，')
        lacks(completed, 'repair.part.correct', 'click')
        lacks(completed, 'repair.socket', '安装当前正确零件')
        lacks(completed, 'repair.calibration', '增加校准值')
        lacks(completed, 'repair.test', 'click')
        summary['passed'] = True
    except Exception as error:
        summary['error'] = str(error)
    finally:
        summary['receiptCount'] = len(receipts)
        summary['apkSha256'] = hashlib.sha256((root / 'app/build/outputs/apk/debug/app-debug.apk').read_bytes()).hexdigest()
        (args.output / 'summary.json').write_text(json.dumps(summary, ensure_ascii=False, indent=2) + '\n')
        print(json.dumps(summary, ensure_ascii=False, indent=2))
    return 0 if summary['passed'] else 1


if __name__ == '__main__':
    raise SystemExit(main())
