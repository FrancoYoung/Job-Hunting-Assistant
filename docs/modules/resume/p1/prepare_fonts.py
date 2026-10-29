#!/usr/bin/env python3
"""Explicit environment preparation: fetch pinned OFL fonts into ignored project storage."""
import hashlib
import json
import os
from pathlib import Path
import subprocess
import tempfile

HERE = Path(__file__).resolve().parent
DESTINATION = HERE.parents[3] / '.tools/resume-p1/fonts'


def digest(path):
    result = hashlib.sha256()
    with path.open('rb') as source:
        for chunk in iter(lambda: source.read(1024 * 1024), b''):
            result.update(chunk)
    return result.hexdigest()


def main():
    manifest = json.loads((HERE / 'font-sources.json').read_text())
    DESTINATION.mkdir(parents=True, exist_ok=True)
    for item in manifest['files']:
        destination = DESTINATION / item['name']
        if destination.exists():
            if digest(destination) != item['sha256']:
                raise RuntimeError(f'{item["name"]}: existing asset differs; inspect it before replacing')
            print('VERIFIED', item['name'])
            continue
        fd, name = tempfile.mkstemp(dir=DESTINATION, prefix='.download-')
        os.close(fd)
        temporary = Path(name)
        try:
            subprocess.run(['curl', '-4', '--fail', '--location', '--silent', '--show-error',
                            '--connect-timeout', '15', '--max-time', '180', '--retry', '2',
                            item['url'], '--output', str(temporary)], check=True)
            if temporary.stat().st_size != item['bytes'] or digest(temporary) != item['sha256']:
                raise RuntimeError('Downloaded font asset did not match the pinned SHA-256')
            os.replace(temporary, destination)
            print('INSTALLED', item['name'])
        finally:
            temporary.unlink(missing_ok=True)


if __name__ == '__main__': main()
