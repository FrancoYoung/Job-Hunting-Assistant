"""Regression checks against false-positive P3 HTTP/PDF acceptance."""
import importlib.util
from pathlib import Path
import tempfile
import unittest
from unittest.mock import Mock, MagicMock

spec = importlib.util.spec_from_file_location('resume_p3_http', Path(__file__).with_name('verify-http.py'))
verify = importlib.util.module_from_spec(spec)
spec.loader.exec_module(verify)


class ExportVerifierTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.report = verify.p2.Report('exports', 'test', Path(self.tmp.name) / 'report.json')

    def tearDown(self): self.tmp.cleanup()

    def test_pdf_bytes_cannot_mask_failed_http_status(self):
        response = (403, {'Content-Type': 'application/pdf', 'Cache-Control': 'no-store',
                          'X-Content-Type-Options': 'nosniff'}, b'%PDF-1.7\n')
        with self.assertRaises(verify.p2.CheckFailed): verify.expect_pdf(self.report, 'protected', response)

    def test_json_success_and_cacheable_pdf_are_not_download_success(self):
        for response in [
            (200, {'Content-Type': 'application/json'}, b'{"code":"OK"}'),
            (200, {'Content-Type': 'application/pdf', 'Cache-Control': 'public, max-age=3600',
                   'X-Content-Type-Options': 'nosniff'}, b'%PDF-1.7\n')]:
            with self.assertRaises(verify.p2.CheckFailed): verify.expect_pdf(self.report, 'private', response)

    def test_denied_download_requires_error_envelope_and_no_pdf(self):
        response = (404, {'Content-Type': 'application/json'},
            b'{"code":"RESOURCE_NOT_FOUND","message":"absent","data":null}')
        verify.expect_denied_file(self.report, 'denied', response, 404, 'RESOURCE_NOT_FOUND')
        for bad in [(404, {'Content-Type': 'application/pdf'}, response[2]),
                    (200, response[1], response[2]),
                    (404, response[1], b'%PDF-1.7\n')]:
            with self.assertRaises(verify.p2.CheckFailed):
                verify.expect_denied_file(self.report, 'bad', bad, 404, 'RESOURCE_NOT_FOUND')

    def test_export_shape_binds_exact_version_and_revision(self):
        receipt = {'versionId': 'version-1', 'revision': 'revision-1'}
        task = {'exportId': 'export-1', 'resumeId': 'resume-1', **receipt, 'scope': 'SAVED',
                'current': True, 'status': 'SUCCEEDED', 'inputHash': 'a' * 64, 'pdfSha256': 'b' * 64}
        verify.shape(self.report, 'correct', task, 'resume-1', receipt)
        for key, value in [('revision', 'newer-revision'), ('versionId', 'other-version'),
                           ('resumeId', 'other-resume'), ('scope', 'CANDIDATE'), ('current', 'true')]:
            with self.assertRaises(verify.p2.CheckFailed):
                verify.shape(self.report, 'wrong', {**task, key: value}, 'resume-1', receipt)

    def test_filename_paths_cannot_escape_resource_segments(self):
        path = verify.file_path('resume/other', 'export?secret', True)
        self.assertEqual('/api/resume/v1/resumes/resume%2Fother/exports/export%3Fsecret/file?download=true', path)

    def test_binary_client_accepts_pdf_success_and_json_error_envelopes(self):
        response = MagicMock()
        response.__enter__.return_value = response
        response.code = 200
        response.headers.items.return_value = [('Content-Type', 'application/pdf')]
        response.read.return_value = b'%PDF-1.7\n'
        client = Mock(base='http://127.0.0.1:18083')
        client.opener.open.return_value = response
        verify.binary_response(client, '/file')
        request = client.opener.open.call_args.args[0]
        self.assertEqual('application/pdf, application/json', request.get_header('Accept'))


if __name__ == '__main__': unittest.main()
