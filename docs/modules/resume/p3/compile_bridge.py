#!/usr/bin/env python3
"""D-owned structured-data bridge. No HTTP, raw TeX, download, or auto-freeze entrypoint."""
from __future__ import annotations

import argparse
from dataclasses import replace
import hashlib
import json
import os
from pathlib import Path
import resource
import sys

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
P1 = HERE.parent / 'p1'
sys.path.insert(0, str(P1))
from compiler import CompileError, RuntimeConfig, _private_root, _verify_manifest, compile_pdf
from render import InputError, TEMPLATE, render_document, validate_photo, verify_text
from verify import inspect_pdf

MAX_INPUT = 512 * 1024
MAX_PDF = 16 * 1024 * 1024
SOURCES = [Path(__file__).resolve(), P1 / 'render.py', P1 / 'compiler.py', P1 / 'verify.py']
SAFE_CODES = {'RENDERER_UNAVAILABLE', 'RESOURCE_CHANGED', 'RUNTIME_NOT_FROZEN', 'FONT_MISSING',
              'OVERFLOW', 'PHOTO_MISSING', 'INVALID_PHOTO', 'TEMPLATE_MISSING', 'INVALID_INPUT',
              'INVALID_URL', 'TIMEOUT', 'RESOURCE_LIMIT', 'COMPILE_FAILED', 'PDF_INVALID',
              'TEXT_MISMATCH', 'CONTENT_OUTSIDE_MARGINS', 'ISOLATION_UNAVAILABLE', 'BUSY'}


def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def identity(config):
    _private_root(config)
    manifest = _verify_manifest(config)
    if not TEMPLATE.is_file():
        raise InputError('TEMPLATE_MISSING', 'template')
    # Source identity is part of the render input: a changed escaping/checking policy cannot
    # silently reuse a PDF produced by an older policy even when fonts/template are unchanged.
    source_hashes = {str(p.relative_to(ROOT)): sha(p) for p in SOURCES}
    return {'templateSha256': sha(TEMPLATE), 'runtimeId': manifest['runtimeId'],
            'fontHashes': {name: manifest['resources'][str(font.resolve())] for name, font in config.fonts.items()},
            'rendererSha256': hashlib.sha256(json.dumps(source_hashes, sort_keys=True).encode()).hexdigest()}


def no_duplicate_keys(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise InputError('INVALID_INPUT', 'duplicate JSON key')
        result[key] = value
    return result


def render(workspace, config):
    request_file = workspace / 'request.json'
    if not request_file.is_file() or request_file.stat().st_size > MAX_INPUT:
        raise InputError('INVALID_INPUT', 'request')
    try:
        request = json.loads(request_file.read_text(encoding='utf-8'), object_pairs_hook=no_duplicate_keys,
                             parse_constant=lambda _: (_ for _ in ()).throw(ValueError()))
    except (ValueError, UnicodeError):
        raise InputError('INVALID_INPUT', 'request') from None
    if not isinstance(request, dict) or set(request) != {'document', 'expectedIdentity'}:
        raise InputError('INVALID_INPUT', 'request')
    current = identity(config)
    if request['expectedIdentity'] != current:
        raise CompileError('RESOURCE_CHANGED', 'Render resources changed since the snapshot was captured')
    document = request['document']
    # P5 receives only a D-frozen normalized PNG at this fixed private path; never fetch E/URLs here.
    if not isinstance(document, dict) or 'photo' not in document:
        raise InputError('INVALID_INPUT', 'document')
    photo_file = workspace / 'photo.png'
    photo = None
    if photo_file.exists():
        if photo_file.is_symlink() or not photo_file.is_file() or photo_file.stat().st_size > 2 * 1024 * 1024:
            raise InputError('INVALID_PHOTO', 'photo file')
        photo = photo_file.read_bytes()
    validate_photo(document['photo'], photo)
    template_copy = workspace / 'template.tex'
    template_copy.write_bytes(TEMPLATE.read_bytes())
    if sha(template_copy) != current['templateSha256']:
        raise CompileError('RESOURCE_CHANGED', 'Template changed while copying it')
    source = render_document(document, template_copy)
    output = workspace / 'result.pdf'
    metadata = compile_pdf(source, photo, output, config)
    verify_text(document, metadata.pop('text'))
    inspect_pdf(output, document, config)
    if identity(config) != current:
        output.unlink(missing_ok=True)
        raise CompileError('RESOURCE_CHANGED', 'Render resources changed during compilation')
    if output.stat().st_size > MAX_PDF or not output.read_bytes().startswith(b'%PDF-'):
        raise CompileError('PDF_INVALID', 'PDF exceeds allowed output bounds')
    return current, metadata['pdfSha256']


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('command', choices=['identity', 'render'])
    parser.add_argument('--root', required=True)
    parser.add_argument('--workspace', required=True)
    args = parser.parse_args()
    response = {'ok': False, 'code': None, 'identity': None, 'pdfSha256': None, 'pages': None}
    try:
        root = Path(args.root).resolve()
        workspace = Path(args.workspace).resolve()
        if root != ROOT or not workspace.is_dir() or not workspace.is_relative_to(root / '.cache/resume-p3/bridge'):
            raise InputError('INVALID_INPUT', 'operator workspace')
        workspace.chmod(0o700)
        resource.setrlimit(resource.RLIMIT_CORE, (0, 0))
        # The pinned CJK font faces are ~25 MiB each and must be copied before the
        # compiler runs. Child tool/PDF limits remain 16 MiB; the bridge needs 64 MiB.
        resource.setrlimit(resource.RLIMIT_FSIZE, (64 * 1024 * 1024, 64 * 1024 * 1024))
        config = replace(RuntimeConfig.discover(root), work_root=workspace / 'compile-jobs')
        if args.command == 'identity':
            value, pdf_hash = identity(config), None
        else:
            value, pdf_hash = render(workspace, config)
        response.update(ok=True, identity=value, pdfSha256=pdf_hash, pages=1 if pdf_hash else None)
    except (InputError, CompileError) as error:
        response['code'] = error.code if error.code in SAFE_CODES else 'RENDERER_UNAVAILABLE'
    except Exception:
        response['code'] = 'RENDERER_UNAVAILABLE'
    # No source body, full paths, subprocess output, or traceback crosses the bridge protocol.
    print(json.dumps(response, ensure_ascii=False, separators=(',', ':')), flush=True)
    return 0 if response['ok'] else 2


if __name__ == '__main__':
    raise SystemExit(main())
