"""Real P1 compiler/OS-isolation tests. Run explicitly on the documented macOS host.

No mock is substituted when XeLaTeX, Poppler or sandbox-exec is unavailable.
"""
import dataclasses
import http.client
import http.server
import json
from pathlib import Path
import signal
import socketserver
import subprocess
import tempfile
import threading
import time
import unittest
from unittest.mock import patch

import compiler
from render import render_document

BASE = Path(__file__).resolve().parent
ROOT = BASE.parents[3]


class CompilerRuntimeTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        base = compiler.RuntimeConfig.discover()
        cls.config = dataclasses.replace(base,
            work_root=base.work_root.parent / 'test-jobs',
            manifest=base.manifest.with_name('test-manifest.json'))
        cls.standard = render_document(json.loads((BASE / 'examples/standard.json').read_text()))
        cls.photo_tex = render_document(json.loads((BASE / 'examples/with-photo.json').read_text()))
        cls.photo = (BASE / 'examples/synthetic-photo.png').read_bytes()
        compiler.freeze_runtime(cls.config, cls.photo_tex, cls.photo)

    def setUp(self):
        self.directory = tempfile.TemporaryDirectory(dir=self.config.work_root.parent, prefix='test-output-')
        self.output = Path(self.directory.name) / 'result.pdf'

    def tearDown(self):
        self.directory.cleanup()
        self.assertEqual(list(self.config.work_root.iterdir()), [], 'Private job contents must always be cleaned')

    def rejected(self, code, tex=None, photo=None, config=None):
        self.output.write_bytes(b'previous-valid-result')
        with self.assertRaises(compiler.CompileError) as caught:
            compiler.compile_pdf(tex or self.standard, photo, self.output, config or self.config)
        self.assertEqual(caught.exception.code, code)
        self.assertEqual(self.output.read_bytes(), b'previous-valid-result')
        return caught.exception

    def test_single_page_chinese_photo_compiles_without_network_and_cleans_job(self):
        result = compiler.compile_pdf(self.photo_tex, self.photo, self.output, self.config)
        self.assertEqual(result['pages'], 1)
        self.assertEqual(result['network'], 'denied')
        self.assertTrue(result['isolated'])
        self.assertTrue(result['jobCleaned'])
        self.assertEqual(result['fontMapping'], 'all-embedded-with-ToUnicode')
        self.assertIn(json.loads((BASE / 'examples/with-photo.json').read_text())['header']['name'], result['text'])
        self.assertEqual(result['pdfSha256'], compiler._sha(self.output))

    def test_overflow_preserves_previous_result(self):
        tex = render_document(json.loads((BASE / 'examples/overflow.json').read_text()))
        self.rejected('OVERFLOW', tex)

    def test_missing_glyph_is_rejected(self):
        tex = render_document(json.loads((BASE / 'examples/missing-glyph.json').read_text()))
        self.rejected('FONT_MISSING', tex)

    def test_pdf_without_explicit_unicode_mapping_is_rejected(self):
        # The installed Fandol CID fonts demonstrate why Poppler extraction alone is insufficient.
        fonts = dict(self.config.fonts)
        for target, source in [('cjk-regular.otf', 'FandolSong-Regular.otf'), ('cjk-bold.otf', 'FandolSong-Bold.otf')]:
            fonts[target] = Path(subprocess.check_output([str(self.config.kpsewhich), source], text=True).strip())
        legacy = dataclasses.replace(self.config, fonts=fonts, manifest=Path(self.directory.name) / 'legacy-manifest.json')
        compiler.freeze_runtime(legacy, self.photo_tex, self.photo)
        self.rejected('PDF_INVALID', self.photo_tex, self.photo, legacy)

    def test_missing_font_is_a_specific_failure(self):
        fonts = dict(self.config.fonts)
        fonts['cjk-regular.otf'] = Path(self.directory.name) / 'missing.otf'
        self.rejected('FONT_MISSING', config=dataclasses.replace(self.config, fonts=fonts))

    def test_missing_isolation_fails_closed(self):
        self.rejected('RUNTIME_MISSING', config=dataclasses.replace(self.config, sandbox=Path('/missing/sandbox-exec')))

    def test_frozen_resource_drift_rejects_before_compiling(self):
        target = Path(self.directory.name) / 'drift.json'
        manifest = json.loads(self.config.manifest.read_text())
        key = next(iter(manifest['resources']))
        manifest['resources'][key] = '0' * 64
        manifest['runtimeId'] = compiler._hash_bytes(json.dumps(manifest['resources'], sort_keys=True).encode())
        target.write_text(json.dumps(manifest))
        self.rejected('RESOURCE_CHANGED', config=dataclasses.replace(self.config, manifest=target))

    def test_compile_error_does_not_return_sensitive_source(self):
        error = self.rejected('COMPILE_FAILED', self.standard.replace('\\begin{document}', '\\begin{document}\\DefinitelyMissingCommand{SECRET_TEST_TEXT}'))
        self.assertNotIn('SECRET_TEST_TEXT', str(error))
        self.assertNotIn('DefinitelyMissingCommand', str(error))

    def test_wall_timeout_terminates_process_and_cleans_files(self):
        tex = self.standard.replace('\\begin{document}', '\\begin{document}\\loop\\iftrue\\repeat')
        started = time.monotonic()
        self.rejected('TIMEOUT', tex, config=dataclasses.replace(self.config, timeout_seconds=1.0))
        self.assertLess(time.monotonic() - started, 5)

    def test_timeout_terminates_spawned_child_group(self):
        with tempfile.TemporaryDirectory(dir=self.config.work_root) as directory:
            job = Path(directory)
            cfg = dataclasses.replace(self.config, timeout_seconds=0.3)
            with self.assertRaises(compiler.CompileError) as caught:
                compiler._run(cfg, job, ['/bin/sh', '-c', 'sleep 30 & child=$!; echo "$child" > child.pid; wait'])
            self.assertEqual(caught.exception.code, 'TIMEOUT')
            child = int((job / 'child.pid').read_text())
            # A terminated child may briefly be a zombie before launchd reaps it.
            state = subprocess.run(['/bin/ps', '-p', str(child), '-o', 'stat='], capture_output=True, text=True).stdout.strip()
            self.assertTrue(not state or state.startswith('Z'), 'Timeout left a running descendant')

    def test_external_commands_are_disabled_even_inside_the_job(self):
        tex = self.standard.replace('\\begin{document}',
            '\\begin{document}\\immediate\\write18{touch escape-marker}'
            '\\IfFileExists{escape-marker}{ShellEnabled}{ShellDisabled}')
        result = compiler.compile_pdf(tex, None, self.output, self.config)
        self.assertIn('ShellDisabled', result['text'])
        self.assertNotIn('ShellEnabled', result['text'])

    def test_diagnostic_file_limit_is_enforced_by_the_os(self):
        with tempfile.TemporaryDirectory(dir=self.config.work_root) as directory:
            config = dataclasses.replace(self.config, max_file_bytes=4096)
            with self.assertRaises(compiler.CompileError) as caught:
                compiler._run(config, Path(directory), ['/usr/bin/yes', 'bounded-output'])
            self.assertEqual(caught.exception.code, 'RESOURCE_LIMIT')
            self.assertLessEqual((Path(directory) / 'diagnostics.tmp').stat().st_size, 4096)

    def test_malformed_photo_rejected(self):
        self.rejected('INVALID_PHOTO', self.photo_tex, b'not an image')

    def test_two_slots_have_no_unbounded_queue(self):
        compiler._SLOTS.acquire()
        compiler._SLOTS.acquire()
        try:
            self.rejected('BUSY')
        finally:
            compiler._SLOTS.release()
            compiler._SLOTS.release()

    def test_environment_drops_secrets_and_tex_overrides(self):
        with patch.dict('os.environ', {'SECRET_TEST_TOKEN': 'secret', 'TEXINPUTS': '/private', 'shell_escape': 't'}):
            environment = compiler._environment(self.config, Path('/private/job'))
        self.assertNotIn('SECRET_TEST_TOKEN', environment)
        self.assertNotIn('TEXINPUTS', environment)
        self.assertEqual(environment['shell_escape'], 'f')
        self.assertEqual(environment['openout_any'], 'p')

    def test_sandbox_blocks_external_read_write_and_network_with_positive_controls(self):
        outside = Path(self.directory.name) / 'outside.txt'
        outside.write_text('synthetic outside sentinel')
        with tempfile.TemporaryDirectory(dir=self.config.work_root) as directory:
            job = Path(directory)
            inside = job / 'inside.txt'
            inside.write_text('inside sentinel')
            self.assertEqual(compiler._run(self.config, job, ['/bin/cat', str(inside)]).strip(), b'inside sentinel')
            for command in [
                ['/bin/cat', str(outside)],
                ['/bin/sh', '-c', 'printf modified > "$1"', 'sh', str(outside)],
            ]:
                with self.assertRaises(compiler.CompileError):
                    compiler._run(self.config, job, command)
            self.assertEqual(outside.read_text(), 'synthetic outside sentinel')
            class Handler(http.server.BaseHTTPRequestHandler):
                def do_GET(self):
                    self.send_response(200); self.end_headers(); self.wfile.write(b'local-probe')
                def log_message(self, *args):
                    pass
            with socketserver.TCPServer(('127.0.0.1', 0), Handler) as server:
                thread = threading.Thread(target=server.serve_forever, daemon=True)
                thread.start()
                try:
                    port = server.server_address[1]
                    connection = http.client.HTTPConnection('127.0.0.1', port, timeout=2)
                    connection.request('GET', '/')
                    self.assertEqual(connection.getresponse().read(), b'local-probe')
                    connection.close()
                    self.assertIn(b'bash', compiler._run(self.config, job, ['/bin/bash', '--version']))
                    network_probe = ['/bin/bash', '-c', f'exec 3<>/dev/tcp/127.0.0.1/{port}']
                    self.assertEqual(subprocess.run(network_probe, capture_output=True, timeout=2).returncode, 0)
                    with self.assertRaises(compiler.CompileError):
                        compiler._run(self.config, job, network_probe)
                finally:
                    server.shutdown(); thread.join(timeout=2)


if __name__ == '__main__':
    unittest.main(verbosity=2)
