#!/usr/bin/env python3
"""Photograph actual MR orders on the selected emulator after the five-order regression."""
import argparse
import json
import subprocess
import time
from pathlib import Path

from PIL import Image, ImageStat


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--device', default='emulator-5554')
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[1]
    args.output.mkdir(parents=True, exist_ok=False)
    receipts = []
    package = 'com.pico.spatial.repairworkshop'

    def call(argv):
        status = json.loads(subprocess.check_output(
            ['pico-cli', 'emulator', 'status', '--adb-device', args.device, '--format', 'json'], text=True))
        if not status.get('data', {}).get('adbOnline'):
            raise RuntimeError('Selected emulator is offline')
        proc = subprocess.run(['pico-cli'] + argv + ['--device', args.device, '--format', 'json'],
                              cwd=root, text=True, capture_output=True, timeout=90)
        result = json.loads(proc.stdout)
        receipts.append({'argv': argv, 'result': result, 'exitCode': proc.returncode})
        if proc.returncode or result.get('tool_status') == 'FAILED':
            raise RuntimeError(str(result))
        return result

    def query():
        return call(['interact', 'query', '--package', package, '--compact'])

    def press(semantic_id):
        # Resolve the current ROM node for each action. Theme switches replace the scene.
        surface = query()['data']
        nodes = surface['controls'] + surface['content']
        target = next(n for n in nodes if n.get('semanticId') == semantic_id)
        result = call(['interact', 'perform', '--package', package, '--node', target['node'],
                       '--action-id', '16'])
        if not result['data'].get('performed'):
            raise RuntimeError('No action performed: ' + semantic_id)

    def wait_text(mark):
        deadline = time.monotonic() + 60
        while mark not in json.dumps(query(), ensure_ascii=False):
            if time.monotonic() >= deadline:
                raise RuntimeError('Visible order did not show ' + mark)
            time.sleep(.3)

    def shoot(name):
        path = args.output.resolve() / (name + '.png')
        size = (2560, 1440) if name == 'landscape' else (3840, 2160)
        call(['capture', 'screenshot', '--spatial', '--size', f'{size[0]}x{size[1]}', '--out', str(path)])
        with Image.open(path) as im:
            im.load()
            if im.size != size or min(ImageStat.Stat(im.convert('RGB')).mean) < 10:
                raise RuntimeError('Invalid decoded screenshot: ' + str(path))
        print(name + ': captured; inspect before publication', flush=True)

    # Distinct authored order and game-state evidence must be visible before each photograph.
    orders = [
        ('radio', '红线那一台', '一字不落'),
        ('radio_contact', '松手就静音', '把鱼筐端上了秤'),
        ('reel', '吃力才打滑', '轻拉咬合，重拉平顺让线'),
        ('lamp', '暖灯重亮', '恢复温暖灯光'),
        ('clock', '滴答归时', '重新准确走时'),
    ]
    try:
        wait_text('已交付 5/5')
        for ident, title, done in orders:
            before = query()
            if done not in json.dumps(before, ensure_ascii=False):
                press('repair.order.' + ident)
            wait_text(done)
            if ident == 'radio':
                shoot('landscape')
                press('repair.order.' + ident)
                wait_text('红线那一台，诊断，')
                press('repair.probe.dial')
                wait_text('指针没动')
            shoot(ident)
    finally:
        (args.output / 'receipts.json').write_text(json.dumps(receipts, ensure_ascii=False, indent=2) + '\n')


if __name__ == '__main__':
    main()
