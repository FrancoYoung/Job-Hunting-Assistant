"""P1 local XeLaTeX feasibility runner, not a production HTTP export service.

Only call with TeX emitted by the controlled renderer. Never accept user TeX.
Every subprocess runs in a macOS sandbox with network denied and private jobs.
"""
from __future__ import annotations

from dataclasses import dataclass
import hashlib
import json
import os
from pathlib import Path
import re
import resource
import shutil
import signal
import subprocess
import tempfile
import threading
import time


class CompileError(RuntimeError):
    def __init__(self, code: str, message: str):
        self.code = code
        super().__init__(message)


_FONT_NAMES = {
    'cjk-regular.otf': 'NotoSerifCJKsc-Regular.otf',
    'cjk-bold.otf': 'NotoSerifCJKsc-Bold.otf',
    'latin-regular.otf': 'texgyreheros-regular.otf',
    'latin-bold.otf': 'texgyreheros-bold.otf',
}
_SLOTS = threading.BoundedSemaphore(2)
_MAX_PDF_BYTES = 16 * 1024 * 1024


@dataclass(frozen=True)
class RuntimeConfig:
    xelatex: Path
    kpsewhich: Path
    tex_root: Path
    pdfinfo: Path
    pdftotext: Path
    pdffonts: Path
    sandbox: Path
    work_root: Path
    manifest: Path
    fonts: dict[str, Path]
    timeout_seconds: float = 15.0
    cpu_seconds: int = 10
    max_file_bytes: int = _MAX_PDF_BYTES

    @classmethod
    def discover(cls, root: Path | None = None) -> 'RuntimeConfig':
        root = Path(root or Path(__file__).resolve().parents[4]).resolve()
        tex_bin = Path('/Library/TeX/texbin')
        kpse = tex_bin / 'kpsewhich'
        def locate(*args: str) -> Path:
            try:
                value = subprocess.check_output([str(kpse), *args], text=True, timeout=10).strip()
            except (OSError, subprocess.SubprocessError):
                raise CompileError('RUNTIME_MISSING', 'Required TeX runtime resource is unavailable') from None
            if not value:
                raise CompileError('RUNTIME_MISSING', 'Required TeX runtime resource is unavailable')
            return Path(value).resolve()
        fonts = {name: (root / '.tools/resume-p1/fonts' / source).resolve()
                 if name.startswith('cjk-') else locate(source)
                 for name, source in _FONT_NAMES.items()}
        if any(not file.is_file() for file in fonts.values()):
            raise CompileError('FONT_MISSING', 'The pinned Noto CJK fonts must be installed; no fallback is permitted')
        return cls(
            tex_bin / 'xelatex', kpse, locate('-var-value=TEXMFROOT'),
            Path(shutil.which('pdfinfo') or '/missing/pdfinfo'),
            Path(shutil.which('pdftotext') or '/missing/pdftotext'),
            Path(shutil.which('pdffonts') or '/missing/pdffonts'),
            Path('/usr/bin/sandbox-exec'), root / '.cache/resume-p1/runtime/jobs',
            root / '.cache/resume-p1/runtime/manifest.json', fonts,
        )


def _sha(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open('rb') as source:
        for chunk in iter(lambda: source.read(1024 * 1024), b''):
            digest.update(chunk)
    return digest.hexdigest()


def _hash_bytes(value: bytes) -> str:
    return hashlib.sha256(value).hexdigest()


def _private_root(config: RuntimeConfig) -> None:
    config.work_root.mkdir(parents=True, exist_ok=True, mode=0o700)
    config.work_root.chmod(0o700)
    if config.timeout_seconds <= 0 or config.cpu_seconds <= 0 or config.max_file_bytes <= 0:
        raise CompileError('INVALID_RUNTIME', 'Resource limits must be positive')
    for executable in [config.xelatex, config.kpsewhich, config.pdfinfo, config.pdftotext, config.pdffonts, config.sandbox]:
        if not executable.is_file() or not os.access(executable, os.X_OK):
            raise CompileError('RUNTIME_MISSING', 'Required isolated compiler executable is unavailable')
    for font in config.fonts.values():
        if not font.is_file():
            raise CompileError('FONT_MISSING', 'A pinned font is missing')
    if set(config.fonts) != set(_FONT_NAMES):
        raise CompileError('FONT_MISSING', 'The four explicit font faces are required')


def _sandbox_policy(config: RuntimeConfig, job: Path) -> str:
    # No user home, /private/tmp, sibling job or project-wide data permission.
    # Metadata access permits path traversal but not reading directory contents.
    read_roots = ['/System', '/usr/lib', '/usr/share', '/usr/bin', '/bin', '/sbin',
                  '/Library/Apple', '/opt/homebrew/Cellar', '/opt/homebrew/opt',
                  str(config.tex_root.resolve()), str(job.resolve())]
    clauses = ' '.join('(subpath ' + json.dumps(p, ensure_ascii=False) + ')' for p in read_roots)
    return '\n'.join([
        '(version 1)', '(deny default)', '(allow process-exec)', '(allow process-fork)',
        '(allow sysctl-read)', '(allow mach-lookup)', '(allow file-read-metadata)',
        '(allow file-read-data ' + clauses + ' (literal "/") (literal "/dev/null") (literal "/dev/urandom"))',
        '(allow file-write* (subpath ' + json.dumps(str(job.resolve()), ensure_ascii=False) + ') (literal "/dev/null"))',
        '(deny network*)',
    ])


def _environment(config: RuntimeConfig, job: Path) -> dict[str, str]:
    # No inherited secrets, proxy settings, TeX search paths or shell commands.
    return {
        'PATH': str(config.xelatex.parent) + ':/usr/bin:/bin',
        'HOME': str(job), 'TMPDIR': str(job), 'LANG': 'en_US.UTF-8', 'LC_ALL': 'en_US.UTF-8',
        'TEXMFHOME': str(job / 'empty-texmf'), 'TEXMFCONFIG': str(job / 'empty-config'),
        'TEXMFVAR': str(job / 'texmf-var'), 'TEXMFOUTPUT': str(job),
        'openin_any': 'p', 'openout_any': 'p', 'shell_escape': 'f',
        'SOURCE_DATE_EPOCH': '1793145600', 'FORCE_SOURCE_DATE': '1',
    }


def _run(config: RuntimeConfig, job: Path, command: list[str], *, timeout: float | None = None) -> bytes:
    policy = job / 'sandbox.sb'
    policy.write_text(_sandbox_policy(config, job), encoding='utf-8')
    def limits():
        resource.setrlimit(resource.RLIMIT_CPU, (config.cpu_seconds, config.cpu_seconds + 1))
        resource.setrlimit(resource.RLIMIT_FSIZE, (config.max_file_bytes, config.max_file_bytes))
        resource.setrlimit(resource.RLIMIT_NOFILE, (128, 128))
        resource.setrlimit(resource.RLIMIT_CORE, (0, 0))
    diagnostics = job / 'diagnostics.tmp'
    try:
        with diagnostics.open('wb') as output_file:
            process = subprocess.Popen(
                [str(config.sandbox), '-f', str(policy), *command], cwd=job,
                env=_environment(config, job), stdin=subprocess.DEVNULL,
                stdout=output_file, stderr=subprocess.STDOUT,
                start_new_session=True, preexec_fn=limits,
            )
            try:
                process.wait(timeout=timeout or config.timeout_seconds)
            except subprocess.TimeoutExpired:
                os.killpg(process.pid, signal.SIGKILL)
                process.wait()
                raise CompileError('TIMEOUT', 'Compiler deadline exceeded; the process group was terminated') from None
    except OSError:
        raise CompileError('RUNTIME_MISSING', 'Isolated compiler process could not start') from None
    if diagnostics.stat().st_size > 2 * 1024 * 1024:
        raise CompileError('RESOURCE_LIMIT', 'Compiler diagnostics exceeded the allowed size')
    output = diagnostics.read_bytes()
    if process.returncode:
        if b'sandbox_init' in output or b'sandbox-exec:' in output:
            raise CompileError('ISOLATION_UNAVAILABLE', 'Operating-system isolation could not be established')
        if process.returncode in [-signal.SIGXCPU, -signal.SIGXFSZ, -signal.SIGKILL]:
            raise CompileError('RESOURCE_LIMIT', 'An operating-system resource limit was reached')
        raise CompileError('COMPILE_FAILED', 'Isolated tool failed; source and diagnostics were not published')
    return output


def _prepare(config: RuntimeConfig, job: Path, tex: str, photo: bytes | None) -> None:
    if not isinstance(tex, str) or not tex.strip() or len(tex.encode('utf-8')) > 128 * 1024:
        raise CompileError('INVALID_INPUT', 'Controlled TeX must be nonempty and at most 128 KiB')
    (job / 'fonts').mkdir(mode=0o700)
    for name, source in config.fonts.items():
        shutil.copyfile(source, job / 'fonts' / name)
    (job / 'main.tex').write_text(tex, encoding='utf-8')
    if photo is not None:
        if len(photo) > 2 * 1024 * 1024 or not photo.startswith(b'\x89PNG\r\n\x1a\n'):
            raise CompileError('INVALID_PHOTO', 'Expected a normalized PNG no larger than 2 MiB')
        (job / 'photo.png').write_bytes(photo)


def _compile(config: RuntimeConfig, job: Path) -> None:
    _run(config, job, [str(config.xelatex), '-no-shell-escape', '-halt-on-error',
                       '-interaction=nonstopmode', '-file-line-error', '-recorder', 'main.tex'])
    log_file = job / 'main.log'
    log = log_file.read_text(encoding='utf-8', errors='replace') if log_file.is_file() else ''
    if re.search(r'Overfull \\[hv]box', log):
        raise CompileError('OVERFLOW', 'Text exceeds the permitted layout; shorten the input')
    if re.search(r'Missing character:|LaTeX Font Warning:|Package fontspec Warning:', log):
        raise CompileError('FONT_MISSING', 'A glyph is missing or a font substitution was requested')
    pdf = job / 'main.pdf'
    if not pdf.is_file() or pdf.stat().st_size > config.max_file_bytes:
        raise CompileError('COMPILE_FAILED', 'Compiler did not produce an acceptable PDF file')


def _resources(config: RuntimeConfig, job: Path) -> dict[str, str]:
    resources: dict[str, str] = {}
    fls = job / 'main.fls'
    if not fls.is_file():
        raise CompileError('COMPILE_FAILED', 'Compiler resource recorder is missing')
    for line in fls.read_text(encoding='utf-8', errors='replace').splitlines():
        if not line.startswith('INPUT '):
            continue
        path = Path(line[6:])
        if not path.is_absolute():
            path = job / path
        path = path.resolve()
        if path.is_relative_to(job.resolve()) or not path.is_file():
            continue
        if not path.is_relative_to(config.tex_root.resolve()):
            raise CompileError('RESOURCE_CHANGED', 'Compiler loaded an unapproved external resource')
        resources[str(path)] = _sha(path)
    for executable in [config.xelatex, config.kpsewhich, config.pdfinfo, config.pdftotext, config.pdffonts,
                       config.xelatex.parent / 'xdvipdfmx']:
        resources[str(executable.resolve())] = _sha(executable)
    for name, font in config.fonts.items():
        resources[str(font.resolve())] = _sha(job / 'fonts' / name)
    return dict(sorted(resources.items()))


def freeze_runtime(config: RuntimeConfig, tex: str, photo: bytes | None = None) -> dict:
    """Explicit operator operation: establish the resource manifest from a trusted template.

    Use a sample exercising bold and optional photo packages. Re-freezing is a
    deliberate runtime version change, never an automatic compile-time repair.
    """
    _private_root(config)
    with tempfile.TemporaryDirectory(prefix='freeze-', dir=config.work_root) as directory:
        job = Path(directory)
        _prepare(config, job, tex, photo)
        _compile(config, job)
        resources = _resources(config, job)
    manifest = {'schemaVersion': 1, 'resources': resources,
                'runtimeId': _hash_bytes(json.dumps(resources, sort_keys=True).encode())}
    config.manifest.parent.mkdir(parents=True, exist_ok=True)
    config.manifest.write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + '\n')
    config.manifest.chmod(0o600)
    return manifest


def _verify_manifest(config: RuntimeConfig) -> dict:
    if not config.manifest.is_file():
        raise CompileError('RUNTIME_NOT_FROZEN', 'Freeze the trusted compiler resource manifest before use')
    try:
        manifest = json.loads(config.manifest.read_text())
        resources = manifest['resources']
        digest = _hash_bytes(json.dumps(resources, sort_keys=True).encode())
        if digest != manifest['runtimeId'] or not resources:
            raise ValueError()
        for file, expected in resources.items():
            path = Path(file)
            if not path.is_file() or _sha(path) != expected:
                raise ValueError()
        configured = [config.xelatex, config.kpsewhich, config.pdfinfo, config.pdftotext, config.pdffonts,
                      config.xelatex.parent / 'xdvipdfmx', *config.fonts.values()]
        for path in configured:
            if resources.get(str(path.resolve())) != _sha(path):
                raise ValueError()
    except (OSError, ValueError, KeyError, TypeError):
        raise CompileError('RESOURCE_CHANGED', 'Pinned compiler resources changed or are unavailable') from None
    return manifest


def compile_pdf(tex: str, photo: bytes | None, output_path: Path, runtime: RuntimeConfig | None = None) -> dict:
    """Compile a controlled snapshot; reject before atomically publishing any invalid PDF."""
    config = runtime or RuntimeConfig.discover()
    if not _SLOTS.acquire(blocking=False):
        raise CompileError('BUSY', 'Both compiler slots are occupied; retry later')
    started = time.monotonic()
    try:
        _private_root(config)
        manifest = _verify_manifest(config)
        with tempfile.TemporaryDirectory(prefix='job-', dir=config.work_root) as directory:
            job = Path(directory)
            _prepare(config, job, tex, photo)
            for name, font in config.fonts.items():
                if _sha(job / 'fonts' / name) != manifest['resources'].get(str(font.resolve())):
                    raise CompileError('RESOURCE_CHANGED', 'Font bytes changed while creating the immutable job input')
            _compile(config, job)
            resources = _resources(config, job)
            if any(manifest['resources'].get(name) != digest for name, digest in resources.items()):
                raise CompileError('RESOURCE_CHANGED', 'Compiler loaded a resource outside the frozen manifest')
            info = _run(config, job, [str(config.pdfinfo), 'main.pdf']).decode('utf-8', errors='replace')
            pages = re.search(r'^Pages:\s+(\d+)', info, re.MULTILINE)
            size = re.search(r'^Page size:\s+([\d.]+) x ([\d.]+) pts', info, re.MULTILINE)
            if not pages or not size:
                raise CompileError('PDF_INVALID', 'PDF page metadata is unavailable')
            page_size = [float(size.group(1)), float(size.group(2))]
            if int(pages.group(1)) != 1:
                raise CompileError('OVERFLOW', 'Resume exceeds one page; input remains unchanged')
            if abs(page_size[0] - 595.276) > 1 or abs(page_size[1] - 841.89) > 1:
                raise CompileError('PDF_INVALID', 'Resume must use portrait A4 paper')
            font_report = _run(config, job, [str(config.pdffonts), 'main.pdf']).decode('utf-8')
            font_rows = [line.split() for line in font_report.splitlines()[2:] if line.strip()]
            if not font_rows or any(len(row) < 6 or row[-5] != 'yes' or row[-3] != 'yes' for row in font_rows):
                raise CompileError('PDF_INVALID', 'Every font must be embedded and provide an explicit Unicode mapping')
            text = _run(config, job, [str(config.pdftotext), '-layout', 'main.pdf', '-']).decode('utf-8')
            if not text.strip():
                raise CompileError('PDF_INVALID', 'Resume has no extractable text')
            data = (job / 'main.pdf').read_bytes()
            output_path = Path(output_path)
            output_path.parent.mkdir(parents=True, exist_ok=True)
            fd, temporary = tempfile.mkstemp(prefix='.resume-', suffix='.pdf', dir=output_path.parent)
            try:
                with os.fdopen(fd, 'wb') as output:
                    output.write(data)
                os.replace(temporary, output_path)
            finally:
                Path(temporary).unlink(missing_ok=True)
            return {'pdfSha256': _hash_bytes(data), 'pages': 1, 'pageSizePt': page_size,
                    'text': text, 'sourceSha256': _hash_bytes(tex.encode('utf-8')),
                    'runtimeId': manifest['runtimeId'],
                    'fontHashes': {name: manifest['resources'][str(source.resolve())] for name, source in config.fonts.items()},
                    'fontMapping': 'all-embedded-with-ToUnicode',
                    'resourceCount': len(resources), 'durationMs': round((time.monotonic() - started) * 1000),
                    'isolated': True, 'network': 'denied', 'jobCleaned': True}
    finally:
        _SLOTS.release()
