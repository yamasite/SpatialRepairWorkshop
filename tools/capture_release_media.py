#!/usr/bin/env python3
"""Capture completed themed scenes serially; reset camera before each relative turn."""
import argparse
import json
import subprocess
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
        status = json.loads(subprocess.check_output(['pico-cli', 'emulator', 'status', '--adb-device', args.device, '--format', 'json'], text=True))
        if not status.get('data', {}).get('adbOnline'):
            raise RuntimeError('Selected emulator is offline')
        proc = subprocess.run(['pico-cli'] + argv + ['--device', args.device, '--format', 'json'], cwd=root,
                              text=True, capture_output=True, timeout=90)
        result = json.loads(proc.stdout)
        receipts.append({'argv': argv, 'result': result, 'exitCode': proc.returncode})
        if proc.returncode or result.get('tool_status') == 'FAILED':
            raise RuntimeError(str(result))
        return result

    try:
        info = call(['app', 'info', package])
        if not info.get('running'):
            raise RuntimeError('Start the verified candidate before capturing')
        for ident, title in [('radio', '调频复活'), ('lamp', '暖灯重亮'), ('clock', '滴答归时')]:
            before = call(['interact', 'query', '--package', package, '--compact'])
            if any(n.get('name') == title for n in before.get('controls', [])):
                result = call(['interact', 'act', '--package', package, '--text', title, '--role', 'Button',
                               '--action', 'click', '--refresh', 'auto', '--compact'])
                if not result.get('performed'):
                    raise RuntimeError('Theme selection was not performed')
            current = call(['interact', 'query', '--package', package, '--compact'])
            if '维修完成' not in json.dumps(current, ensure_ascii=False):
                raise RuntimeError('Completion screenshots require a completed repair')
            call(['camera', 'reset'])
            call(['camera', 'move', '--intent-json', '{"version":1,"steps":[{"kind":"in-place","horizontalDegrees":0,"verticalDegrees":-25}]}'])
            path = args.output.resolve() / (ident + '.png')
            call(['capture', 'screenshot', '--spatial', '--size', '2560x1440', '--out', str(path)])
            with Image.open(path) as im:
                im.load()
                if im.size != (2560, 1440) or max(ImageStat.Stat(im.convert('RGB')).mean) < 1:
                    raise RuntimeError('Invalid decoded screenshot: ' + str(path))
            print(ident + ': captured; visual inspection required', flush=True)
    finally:
        try:
            call(['camera', 'reset'])
        finally:
            (args.output / 'receipts.json').write_text(json.dumps(receipts, ensure_ascii=False, indent=2) + '\n')


if __name__ == '__main__':
    main()
