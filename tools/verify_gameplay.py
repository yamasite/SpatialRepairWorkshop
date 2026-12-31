#!/usr/bin/env python3
"""Run the five physical repairs on the installed candidate; verify restored public state."""
import argparse
import json
import subprocess
import time
from pathlib import Path

PACKAGE = 'com.pico.spatial.repairworkshop'
TEST = 'com.example.spatialrepairworkshop.WorkshopEntityTest'
ROOT = Path(__file__).resolve().parents[1]
TICKETS = {f'repair.order.{order}' for order in ('radio', 'radio_contact', 'reel', 'lamp', 'clock')}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--device', default='emulator-5554')
    parser.add_argument('--output', type=Path, required=True)
    parser.add_argument('--capture', action='store_true', help='Save the restored workbench view')
    args = parser.parse_args()
    args.output.mkdir(parents=True, exist_ok=False)

    def gate():
        p = subprocess.run(['pico-cli', 'emulator', 'status', '--adb-device', args.device, '--format', 'json'],
                           capture_output=True, text=True, timeout=40, check=True)
        status = json.loads(p.stdout)['data']
        if not status.get('adbOnline'):
            raise RuntimeError('Selected emulator is offline')

    def command(argv, name, on_device=True, timeout=90):
        if on_device:
            gate()
        p = subprocess.run(argv, cwd=ROOT, capture_output=True, text=True, timeout=timeout)
        (args.output / (name + '.txt')).write_text(p.stdout + p.stderr)
        if p.returncode:
            raise RuntimeError(f'{name} failed: {p.stderr or p.stdout[-500:]}')
        return p.stdout

    def cli(argv, name, on_device=True):
        result = json.loads(command(['pico-cli', *argv, '--format', 'json'], name, on_device))
        if result.get('tool_status') == 'FAILED':
            raise RuntimeError(result['summary'])
        return result['data']

    summary = {'device': args.device, 'physicalGesturesVerified': False, 'passed': False}
    try:
        adb = ['adb', '-s', args.device, 'shell']
        paths = command(adb + ['pm', 'path', PACKAGE], 'installed-package').splitlines()
        base = next(path.removeprefix('package:') for path in paths if path.endswith('/base.apk'))
        summary['apkSha256'] = command(adb + ['sha256sum', base], 'installed-apk-sha256').split()[0]
        if not cli(['accessibility', 'project-audit', '--project', str(ROOT)], 'project-audit', False)['passed']:
            raise RuntimeError('Project audit rejected')
        run = command(adb + ['am', 'instrument', '-w', '-r', '-e', 'class', TEST,
                               PACKAGE + '.test/androidx.test.runner.AndroidJUnitRunner'],
                      'entity-regression', timeout=1200)
        if 'OK (1 test)' not in run or 'INSTRUMENTATION_CODE: -1' not in run:
            raise RuntimeError('Five-order entity regression did not pass')
        cli(['app', 'launch', PACKAGE, '--device', args.device], 'restore-launch')
        deadline = time.monotonic() + 100
        for step in range(100):
            surface = cli(['interact', 'query', '--package', PACKAGE, '--device', args.device, '--compact'],
                          f'restore-{step}')
            nodes = {n.get('semanticId'): n for n in surface.get('controls', []) + surface.get('content', [])}
            if 'repair.order_panel' in nodes:
                raise RuntimeError('Legacy screen order panel is still present')
            statement = nodes.get('repair.journal', {}).get('value', '')
            if (statement.startswith('滴答归时，已交付，') and '已交付 5/5' in statement
                    and '今早听着潮讯开的摊。给你留了条鱼。——岚' in statement
                    and TICKETS.issubset(nodes) and 'repair.item' in nodes):
                summary['restoredJournal'] = statement
                break
            if time.monotonic() >= deadline:
                raise RuntimeError('Unable to confirm restored five-order state in the physical journal')
            time.sleep(.4)
        else:
            raise RuntimeError('Journal unavailable')
        contract = json.loads((ROOT / '.pico/accessibility/contract.json').read_text())
        # The restored clock has no probe targets and no uninstalled-part snap preview.
        required = [c['contractId'] for c in contract['components']
                    if not c['semanticId'].startswith('repair.probe.') and c['semanticId'] != 'repair.snap_preview']
        audit = cli(['accessibility', 'runtime-audit', '--project', str(ROOT), '--device', args.device,
                     '--package', PACKAGE, '--scenario', 'restored-clock', '--components', ','.join(required)],
                    'restored-runtime-audit')
        if not audit['passed']:
            raise RuntimeError('Restored clock runtime audit rejected')
        if args.capture:
            cli(['capture', 'screenshot', '--device', args.device, '--spatial', '--size', '2560x1440',
                 '--out', str(args.output.resolve() / 'restored-clock.png')], 'restored-screenshot')
        summary['passed'] = True
    except Exception as failure:
        summary['error'] = str(failure)
    (args.output / 'summary.json').write_text(json.dumps(summary, ensure_ascii=False, indent=2) + '\n')
    print(json.dumps(summary, ensure_ascii=False, indent=2), flush=True)
    return 0 if summary['passed'] else 1


if __name__ == '__main__':
    raise SystemExit(main())
