"""Guard against false-positive HTTP acceptance and leaking private responses."""
import importlib.util
import json
from pathlib import Path
import tempfile
import unittest

SPEC = importlib.util.spec_from_file_location('resume_p2_http', Path(__file__).with_name('verify-http.py'))
HTTP = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(HTTP)


class HttpVerifierTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.path = Path(self.directory.name) / 'report.json'
        self.report = HTTP.Report('run', 'fictional-run', self.path)

    def tearDown(self):
        self.directory.cleanup()

    def test_success_body_cannot_mask_wrong_http_status(self):
        with self.assertRaises(HTTP.CheckFailed):
            self.report.http('wrong-http', (500, {'code': 'OK', 'message': 'success', 'data': {}}))
        self.assertFalse(self.report.value['checks'][-1]['passed'])

    def test_wrong_api_code_or_malformed_envelope_cannot_pass(self):
        for response in [(200, None), (200, {'code': 'OK', 'data': {}}),
                         (200, {'code': 'FAILED', 'message': 'failure', 'data': {}})]:
            with self.subTest(response=response), self.assertRaises(HTTP.CheckFailed):
                self.report.http('invalid-envelope', response)

    def test_failed_response_must_not_include_private_data(self):
        with self.assertRaises(HTTP.CheckFailed):
            self.report.http('error-data', (404, {'code': 'RESOURCE_NOT_FOUND', 'message': 'missing',
                'data': {'document': 'private-body'}}), 404, 'RESOURCE_NOT_FOUND')

    def test_report_does_not_keep_body_message_or_unsafe_code(self):
        marker = 'private-body-cookie-password'
        with self.assertRaises(HTTP.CheckFailed):
            self.report.http('safe-failure', (400, {'code': marker, 'message': marker, 'data': marker}))
        self.report.finish(False, 'safe-failure')
        value = self.path.read_text()
        self.assertNotIn(marker, value)
        self.assertEqual('INVALID_ENVELOPE', json.loads(value)['checks'][0]['actualCode'])
        self.assertEqual(0o600, self.path.stat().st_mode & 0o777)

    def test_only_loopback_origins_without_credentials_or_paths_allowed(self):
        self.assertEqual('http://127.0.0.1:18082', HTTP.loopback_url('http://127.0.0.1:18082/'))
        for url in ['https://example.com', 'http://user:secret@localhost', 'http://localhost/extra',
                    'file:///tmp/x', 'http://localhost?query=secret']:
            with self.subTest(url=url), self.assertRaises(ValueError):
                HTTP.loopback_url(url)

    def test_private_state_write_is_atomic_and_restricts_permissions(self):
        state = Path(self.directory.name) / 'private/state.json'
        HTTP.private_json(state, {'phase': 'before'})
        HTTP.private_json(state, {'phase': 'after'})
        self.assertEqual({'phase': 'after'}, json.loads(state.read_text()))
        self.assertEqual(0o700, state.parent.stat().st_mode & 0o777)
        self.assertEqual(0o600, state.stat().st_mode & 0o777)
        self.assertFalse(state.with_name('state.json.tmp').exists())


if __name__ == '__main__':
    unittest.main(verbosity=2)
