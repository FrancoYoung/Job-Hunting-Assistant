#!/usr/bin/env python3
"""Recheck the pinned one-page capacity boundary without overwriting P1 historical evidence."""
import hashlib
import importlib.util
import json
from pathlib import Path
import subprocess
import sys

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
sys.dont_write_bytecode = True
sys.path.insert(0, str(HERE.parent / 'p1'))
spec = importlib.util.spec_from_file_location('p1_verify', HERE.parent / 'p1/verify.py')
p1 = importlib.util.module_from_spec(spec); spec.loader.exec_module(p1)


def main():
    runtime = p1.RuntimeConfig.discover(ROOT)
    output = HERE / 'artifacts/near-capacity.pdf'
    document = p1.load('near-capacity')
    metadata = p1.publish(document, None, output, runtime)
    original = output.read_bytes()
    rejection = p1.check_rejection('one-extra-bullet-is-not-a-single-page-export',
        lambda: p1.publish(p1.load('near-overflow'), None, output, runtime), {'OVERFLOW'})
    if output.read_bytes() != original: raise RuntimeError('Rejected overflow replaced accepted PDF')
    subprocess.run(['pdftoppm', '-scale-to', '1400', '-singlefile', '-png', str(output), str(output.with_suffix(''))], check=True, timeout=20)
    if list(runtime.work_root.iterdir()): raise RuntimeError('Private compiler tasks remain')
    report = {'stage': 'P6', 'passed': True, 'scope': 'Pinned synthetic near-capacity layout, real XeLaTeX, no B/E provider',
        'checks': [{'id': 'near-capacity-a4-single-page', 'passed': True, **metadata}, rejection],
        'previousPdfUnchangedAfterOverflow': True, 'sha256': hashlib.sha256(original).hexdigest(),
        'pdf': 'artifacts/near-capacity.pdf', 'visualReview': 'requires separate rendered-page inspection'}
    (HERE / 'layout-verification.json').write_text(json.dumps(report, ensure_ascii=False, indent=2) + '\n')
    print('PASS: 2 real layout boundary checks; P1 historical artifacts unchanged')


if __name__ == '__main__': main()
