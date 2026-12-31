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

    def click(label, semantic=False):
        selector = ['--semantic-id', label] if semantic else ['--text', label, '--role', 'Button']
        result = call(['interact', 'act', '--package', package] + selector + [
                       '--action', 'click', '--arguments', '{}', '--refresh', 'auto', '--compact'])
        if not result.get('performed', result.get('data', {}).get('performed')):
            raise RuntimeError('No action performed: ' + label)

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
        ('reel', '吃力才打滑', '负载下线杯稳稳收线'),
        ('lamp', '暖灯重亮', '恢复温暖灯光'),
        ('clock', '滴答归时', '重新准确走时'),
    ]
    try:
        wait_text('5 / 5')
        for ident, title, done in orders:
            before = query()
            if done not in json.dumps(before, ensure_ascii=False):
                click(title)
            wait_text(done)
            if ident == 'radio':
                shoot('landscape')
                click('重新开始')
                click('repair.probe.dial', semantic=True)
                wait_text('指针没动')
            shoot(ident)
    finally:
        (args.output / 'receipts.json').write_text(json.dumps(receipts, ensure_ascii=False, indent=2) + '\n')


if __name__ == '__main__':
    main()
