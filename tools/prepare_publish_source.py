#!/usr/bin/env python3
"""Prepare a local source export without rewriting the development repository history."""
import argparse
import hashlib
import json
import shutil
import subprocess
from pathlib import Path


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--output', type=Path, required=True)
    parser.add_argument('--init-git', action='store_true')
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[1]
    output = args.output.resolve()
    if output == root or output in root.parents:
        raise SystemExit('Output must not replace the development repository or its parent')
    output.mkdir(parents=True, exist_ok=False)
    # Include new production files; git ls-files alone omits uncommitted runtime resources.
    paths = subprocess.check_output(['git', 'ls-files', '--cached', '--others', '--exclude-standard', '-z'],
                                    cwd=root).decode().split('\0')
    # Original operation receipts and third-party reference crops stay in the development checkout.
    excluded = ('design/icon/reports/', 'design/icon/review/reference-', 'editor/evidence/',
                'editor/UserSettings/', 'editor/handoff-verification.json', 'editor/.Library/',
                '.scratch/', 'tools/__pycache__/', 'design/verification/', 'design/screenshots/',
                'design/model-generation/')
    hashes, omitted = {}, []
    for relative in paths:
        if not relative:
            continue
        source = root / relative
        if not source.is_file() or relative.startswith(excluded):
            omitted.append(relative)
            continue
        if source.is_symlink():
            raise SystemExit('Review symlink input before export: ' + relative)
        destination = output / relative
        destination.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(source, destination)
        hashes[relative] = hashlib.sha256(destination.read_bytes()).hexdigest()
    # Publication uploads are deliberately ignored by source Git, but needed by local Release CLI.
    media = root / 'assets'
    if media.is_dir():
        shutil.copytree(media, output / 'assets')
    if args.init_git:
        subprocess.run(['git', 'init', '-b', 'main'], cwd=output, check=True, capture_output=True)
        subprocess.run(['git', 'add', '.'], cwd=output, check=True)
        subprocess.run(['git', 'commit', '-m', 'Prepare repair workshop publication source'],
                       cwd=output, check=True, capture_output=True)
    print(json.dumps({'scope': 'local-publication-source-export',
                      'developmentCommit': subprocess.check_output(['git', 'rev-parse', 'HEAD'], cwd=root).decode().strip(),
                      'copiedFiles': len(hashes), 'omittedLocalEvidence': omitted, 'hashes': hashes,
                      'publicDependenciesVerified': False, 'cloudBuildVerified': False}, indent=2))


if __name__ == '__main__':
    main()
