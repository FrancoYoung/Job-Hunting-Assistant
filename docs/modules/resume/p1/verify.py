#!/usr/bin/env python3
"""Reproduce the fictional P1 PDFs and their text/layout acceptance evidence."""
import argparse
import copy
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile
import xml.etree.ElementTree as ET

from compiler import CompileError, RuntimeConfig, compile_pdf, freeze_runtime
from render import InputError, TEMPLATE, document_hash, render_document, validate_photo, verify_text

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
EXAMPLES = HERE / 'examples'
ARTIFACTS = HERE / 'artifacts'
CACHE = ROOT / '.cache/resume-p1'


def load(name):
    return json.loads((EXAMPLES / (name + '.json')).read_text(encoding='utf-8'))


def photo_bytes(document):
    # Fixed operator-owned fixture, not an arbitrary path from a browser or JSON.
    return (EXAMPLES / 'synthetic-photo.png').read_bytes() if document['photo'] else None


def inspect_pdf(pdf, document, runtime):
    xml = subprocess.check_output([str(runtime.pdftotext), '-bbox', str(pdf), '-'], timeout=10)
    tree = ET.fromstring(xml)
    pages = tree.findall('.//{*}page')
    if len(pages) != 1:
        raise InputError('OVERFLOW', 'PDF page count')
    page = pages[0]
    width, height = float(page.attrib['width']), float(page.attrib['height'])
    boxes = [[float(word.attrib[k]) for k in ('xMin', 'yMin', 'xMax', 'yMax')]
             for word in page.findall('.//{*}word')]
    if not boxes:
        raise InputError('TEXT_MISMATCH', 'empty page')
    # Font glyph extents can slightly exceed the TeX baseline box; keep 1.5 pt tolerance.
    margin = document['layout']['marginMm'] * 72 / 25.4 - 1.5
    if any(x0 < margin or y0 < margin or x1 > width - margin or y1 > height - margin
           for x0, y0, x1, y1 in boxes):
        raise InputError('CONTENT_OUTSIDE_MARGINS', 'PDF text bounding boxes')
    fonts = subprocess.check_output(['pdffonts', str(pdf)], text=True, timeout=10)
    rows = fonts.splitlines()[2:]
    flags = [re.search(r'\s+(yes|no)\s+(yes|no)\s+(yes|no)\s+\d+\s+\d+\s*$', row) for row in rows]
    if not rows or any(not flag or flag[1] != 'yes' or flag[3] != 'yes' for flag in flags):
        raise InputError('FONT_MISSING', 'embedded PDF fonts')
    # The full font table is safe for these fictional samples; no document body is included.
    return {'wordBoxes': len(boxes), 'textTopPt': min(b[1] for b in boxes),
            'textBottomPt': max(b[3] for b in boxes), 'insideMargins': True,
            'fontTable': rows}


def publish(document, photo, output, runtime):
    """Only publish after BOTH compile-time and extracted-text checks have passed."""
    source = render_document(document)
    validate_photo(document['photo'], photo)
    CACHE.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix='validate-', dir=CACHE) as directory:
        staged = Path(directory) / 'candidate.pdf'
        metadata = compile_pdf(source, photo, staged, runtime)
        verify_text(document, metadata.pop('text'))
        metadata.update(inspect_pdf(staged, document, runtime))
        metadata.update(documentSha256=document_hash(document),
                        templateSha256=hashlib.sha256(TEMPLATE.read_bytes()).hexdigest(),
                        photoSha256=document['photo']['sha256'] if document['photo'] else None)
        output.parent.mkdir(parents=True, exist_ok=True)
        os.replace(staged, output)
        return metadata


def check_rejection(name, operation, accepted):
    try:
        operation()
    except (InputError, CompileError) as error:
        if error.code not in accepted:
            raise RuntimeError(f'{name}: expected {sorted(accepted)}, got {error.code}') from None
        return {'id': name, 'passed': True, 'code': error.code}
    raise RuntimeError(f'{name}: invalid input unexpectedly succeeded')


def verify(runtime):
    results = []
    names = ['standard', 'mixed-long-links', 'with-photo', 'special-characters', 'near-capacity']
    for name in names:
        document = load(name)
        before = copy.deepcopy(document)
        metadata = publish(document, photo_bytes(document), ARTIFACTS / (name + '.pdf'), runtime)
        if document != before:
            raise RuntimeError('Rendering changed the source document')
        results.append({'id': name, 'passed': True, 'pdf': 'artifacts/' + name + '.pdf', **metadata})
        subprocess.run(['pdftoppm', '-scale-to', '1400', '-singlefile', '-png',
                        str(ARTIFACTS / (name + '.pdf')), str(ARTIFACTS / name)], check=True, timeout=20)
        print('PASS', name, flush=True)
    # A failed replacement must preserve an already accepted artifact, byte for byte.
    existing = ARTIFACTS / 'standard.pdf'
    original = existing.read_bytes()
    results.append(check_rejection('overflow-keeps-previous-pdf',
        lambda: publish(load('overflow'), None, existing, runtime), {'OVERFLOW'}))
    if existing.read_bytes() != original:
        raise RuntimeError('Failure replaced a previously accepted PDF')
    near_pdf = ARTIFACTS / 'near-capacity.pdf'
    near_original = near_pdf.read_bytes()
    oversized = load('near-overflow')
    untouched = copy.deepcopy(oversized)
    results.append(check_rejection('one-more-bullet-overflows',
        lambda: publish(oversized, None, near_pdf, runtime), {'OVERFLOW'}))
    if oversized != untouched or near_pdf.read_bytes() != near_original:
        raise RuntimeError('Overflow changed the input or previous PDF')
    # Explicit user shortening by exactly one bullet; layout and all other content stay fixed.
    adjusted = copy.deepcopy(oversized)
    adjusted['sections'][1]['entries'][0]['bullets'].pop()
    if adjusted != load('near-capacity'):
        raise RuntimeError('Capacity fixtures differ by more than one final bullet')
    results.append({'id': 'shorten-and-recompile', 'passed': True,
                    **publish(adjusted, None, CACHE / 'adjusted.pdf', runtime)})
    results.append(check_rejection('missing-glyph',
        lambda: publish(load('missing-glyph'), None, CACHE / 'invalid.pdf', runtime), {'FONT_MISSING'}))
    results.append(check_rejection('missing-photo',
        lambda: publish(load('with-photo'), None, CACHE / 'invalid.pdf', runtime), {'PHOTO_MISSING'}))
    results.append(check_rejection('missing-template',
        lambda: render_document(load('standard'), CACHE / 'absent-template.tex'), {'TEMPLATE_MISSING'}))
    tampered = photo_bytes(load('with-photo')) + b'not-the-saved-photo'
    results.append(check_rejection('changed-photo',
        lambda: publish(load('with-photo'), tampered, CACHE / 'invalid.pdf', runtime), {'INVALID_PHOTO'}))
    if list(runtime.work_root.iterdir()):
        raise RuntimeError('Private compiler task files were left behind')
    report = {'stage': 'P1', 'scope': 'fictional local feasibility; not production export or business integration',
              'passed': True, 'results': results, 'privateJobsCleaned': True,
              'visualReview': 'Separate human/agent visual inspection recorded in P1 acceptance document.',
              'runtimeManifest': str(runtime.manifest.relative_to(ROOT))}
    (HERE / 'verification.json').write_text(json.dumps(report, ensure_ascii=False, indent=2) + '\n')
    print(f'PASS: {len(results)} sample/negative checks; report {HERE / "verification.json"}')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('command', choices=['freeze', 'verify'])
    args = parser.parse_args()
    runtime = RuntimeConfig.discover(ROOT)
    if args.command == 'freeze':
        sample = load('with-photo')
        manifest = freeze_runtime(runtime, render_document(sample), photo_bytes(sample))
        print(json.dumps({'runtimeId': manifest['runtimeId'], 'manifest': str(runtime.manifest)}, indent=2))
    else:
        verify(runtime)


if __name__ == '__main__': main()
