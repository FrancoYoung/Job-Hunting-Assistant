#!/usr/bin/env python3
"""P3 real-login export acceptance. Run with a Python that already has pypdf.

  /opt/anaconda3/bin/python docs/modules/resume/p3/verify-http.py --base-url http://127.0.0.1:18083

Uses the P2 HTTP client unchanged. Only loopback is allowed; credentials stay in
0600 ignored state. Downloads are fictional acceptance artifacts, never real resumes.
The caller starts the real MySQL backend and the controlled XeLaTeX bridge.
"""
from __future__ import annotations

import argparse
import copy
from datetime import datetime, timezone
import hashlib
import importlib.util
import io
import json
from pathlib import Path
import re
import secrets
import subprocess
import sys
import time
from urllib.error import HTTPError, URLError
from urllib.parse import quote, urlencode
from urllib.request import Request

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
CACHE = ROOT / '.cache/resume-p3/http'
spec = importlib.util.spec_from_file_location('resume_p2_http', HERE.parent / 'p2/verify-http.py')
p2 = importlib.util.module_from_spec(spec)
spec.loader.exec_module(p2)
sys.path.insert(0, str(HERE.parent / 'p1'))
from render import verify_text

MAX_PDF = 16 * 1024 * 1024


def sha(value):
    return hashlib.sha256(value).hexdigest()


def file_path(resume_id, export_id, download=False):
    return p2.at(resume_id, '/exports/' + quote(export_id, safe='') + '/file') + ('?download=true' if download else '')


def task_path(resume_id, export_id):
    return p2.at(resume_id, '/exports/' + quote(export_id, safe=''))


def list_path(resume_id, receipt):
    return p2.at(resume_id, '/exports?') + urlencode({'versionId': receipt['versionId'], 'revision': receipt['revision']})


def binary_response(client, path):
    # A successful response is PDF; protected/error responses use the JSON API envelope.
    request = Request(client.base + path, headers={'Accept': 'application/pdf, application/json'}, method='GET')
    try:
        response = client.opener.open(request, timeout=20)
    except HTTPError as error:
        response = error
    except (URLError, TimeoutError, OSError):
        raise p2.CheckFailed('binary-transport-failure') from None
    with response:
        content = response.read(MAX_PDF + 1)
        return response.code, dict(response.headers.items()), content


def header(headers, name):
    return next((value for key, value in headers.items() if key.lower() == name.lower()), '')


def expect_pdf(report, label, response):
    status, headers, body = response
    report.assert_true(label + '-status-type', status == 200
        and header(headers, 'Content-Type').split(';')[0].strip() == 'application/pdf')
    report.assert_true(label + '-valid-bounded-pdf', 5 < len(body) <= MAX_PDF and body.startswith(b'%PDF-'))
    report.assert_true(label + '-private-no-store', 'no-store' in header(headers, 'Cache-Control').lower())
    report.assert_true(label + '-no-sniff', header(headers, 'X-Content-Type-Options').lower() == 'nosniff')
    return body


def expect_denied_file(report, label, response, expected_status, expected_code):
    status, headers, body = response
    try:
        envelope = json.loads(body)
    except (ValueError, UnicodeError):
        envelope = None
    report.http(label, (status, envelope), expected_status, expected_code)
    report.assert_true(label + '-no-pdf-bytes', not body.startswith(b'%PDF-')
        and header(headers, 'Content-Type').split(';')[0].strip() != 'application/pdf')


def shape(report, label, task, resume_id, receipt):
    report.assert_true(label, isinstance(task, dict)
        and isinstance(task.get('exportId'), str) and bool(task['exportId'])
        and task.get('resumeId') == resume_id
        and task.get('versionId') == receipt['versionId'] and task.get('revision') == receipt['revision']
        and task.get('scope') == 'SAVED' and isinstance(task.get('current'), bool)
        and task.get('status') in ('QUEUED', 'RUNNING', 'SUCCEEDED', 'FAILED', 'CANCELLED')
        and isinstance(task.get('inputHash'), str) and bool(re.fullmatch('[0-9a-f]{64}', task['inputHash'])))
    if task.get('status') == 'SUCCEEDED':
        report.assert_true(label + '-pdf-digest', isinstance(task.get('pdfSha256'), str)
            and bool(re.fullmatch('[0-9a-f]{64}', task['pdfSha256'])))


def request_export(client, report, label, resume_id, receipt):
    task = report.http(label, client.request('POST', p2.at(resume_id, '/exports'),
        {'versionId': receipt['versionId'], 'revision': receipt['revision']}))
    shape(report, label + '-snapshot-identity', task, resume_id, receipt)
    return task


def wait_export(client, report, label, resume_id, initial, receipt, expected='SUCCEEDED'):
    deadline = time.monotonic() + 90
    task = initial
    polls = 0
    while task['status'] in ('QUEUED', 'RUNNING') and time.monotonic() < deadline:
        time.sleep(0.25)
        polls += 1
        task = report.http(label + '-poll-' + str(polls), client.request('GET', task_path(resume_id, task['exportId'])))
    shape(report, label + '-final-identity', task, resume_id, receipt)
    report.assert_true(label + '-expected-final-state', task['status'] == expected)
    return task


def inspect_pdf(report, label, data, document, output):
    import pypdf
    reader = pypdf.PdfReader(io.BytesIO(data))
    report.assert_true(label + '-one-page', len(reader.pages) == 1)
    page = reader.pages[0]
    width, height = float(page.mediabox.width), float(page.mediabox.height)
    report.assert_true(label + '-a4', abs(width - 595.276) <= 1 and abs(height - 841.89) <= 1)
    verify_text(document, page.extract_text())
    report.assert_true(label + '-full-unicode-text', True)
    report.assert_true(label + '-explicit-unicode-maps', all('/ToUnicode' in font.get_object()
        for font in page['/Resources']['/Font'].values()))
    actual_links = set()
    for reference in page.get('/Annots', []):
        action = reference.get_object().get('/A')
        if action and action.get('/S') == '/URI': actual_links.add(str(action['/URI']))
    report.assert_true(label + '-links-match', actual_links == {c['url'] for c in document['header']['contacts'] if c['url']})
    output.write_bytes(data)
    output.chmod(0o600)
    extracted = subprocess.check_output(['pdftotext', '-layout', '-enc', 'UTF-8', str(output), '-'], timeout=15).decode()
    verify_text(document, extracted)
    report.assert_true(label + '-independent-poppler-text', True)
    subprocess.run(['pdftoppm', '-scale-to', '1400', '-singlefile', '-png', str(output), str(output.with_suffix(''))],
                   check=True, timeout=20, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    report.value.setdefault('artifacts', []).append({'sample': label, 'pdf': output.name, 'png': output.with_suffix('.png').name,
        'sha256': sha(data), 'pages': 1, 'widthPt': width, 'heightPt': height, 'pypdfVersion': pypdf.__version__})


def save(client, report, label, resume_id, document, base):
    return report.http(label, client.request('POST', p2.at(resume_id, '/save'),
        p2.save_request(document, base.get('versionId'), base.get('revision'))))


def run(client, report, state, state_path):
    p2.login(client, state['accounts']['owner'], report, 'owner-register', register=True)
    other = p2.Client(client.base)
    p2.login(other, state['accounts']['other'], report, 'other-register', register=True)
    _, draft = p2.create(client, report, state, state_path, 'owner', 'P3 虚构导出简历')
    _, unrelated = p2.create(client, report, state, state_path, 'owner', 'P3 同账号另一份简历')
    resume_id = draft['resumeId']
    document = json.loads((HERE.parent / 'p1/examples/standard.json').read_text())
    first = save(client, report, 'first-save', resume_id, document, draft)
    first_task = request_export(client, report, 'first-export', resume_id, first)
    first_task = wait_export(client, report, 'first-export', resume_id, first_task, first)
    report.assert_true('first-export-is-current', first_task['current'])
    first_pdf = expect_pdf(report, 'first-preview', binary_response(client, file_path(resume_id, first_task['exportId'])))
    report.assert_true('first-bytes-match-persisted-digest', sha(first_pdf) == first_task['pdfSha256'])
    download = binary_response(client, file_path(resume_id, first_task['exportId'], True))
    report.assert_true('download-disposition', header(download[1], 'Content-Disposition').lower().startswith('attachment;'))
    report.assert_true('preview-and-download-identical', first_pdf == expect_pdf(report, 'first-download', download))
    inspect_pdf(report, 'standard', first_pdf, document, state_path.with_name('standard.pdf'))
    cached = request_export(client, report, 'cached-export', resume_id, first)
    report.assert_true('cache-reuses-identical-artifact', cached['exportId'] == first_task['exportId']
        and cached['inputHash'] == first_task['inputHash'] and cached['status'] == 'SUCCEEDED')
    listed = report.http('list-exact-first-revision', client.request('GET', list_path(resume_id, first)))
    report.assert_true('list-only-first-revision', len(listed) == 1 and listed[0]['exportId'] == first_task['exportId'])

    anonymous = p2.Client(client.base)
    expect_denied_file(report, 'anonymous-download', binary_response(anonymous, file_path(resume_id, first_task['exportId'])),
                       401, 'UNAUTHENTICATED')
    for label, path in [('foreign-status', task_path(resume_id, first_task['exportId'])),
                        ('foreign-list', list_path(resume_id, first))]:
        report.http(label, other.request('GET', path), 404, 'RESOURCE_NOT_FOUND')
    report.http('foreign-cache-request', other.request('POST', p2.at(resume_id, '/exports'),
        {'versionId': first['versionId'], 'revision': first['revision']}), 404, 'RESOURCE_NOT_FOUND')
    expect_denied_file(report, 'foreign-download', binary_response(other, file_path(resume_id, first_task['exportId'])),
                       404, 'RESOURCE_NOT_FOUND')
    report.http('same-owner-wrong-resume-task', client.request('GET', task_path(unrelated['resumeId'], first_task['exportId'])),
                404, 'RESOURCE_NOT_FOUND')
    expect_denied_file(report, 'same-owner-wrong-resume-download',
        binary_response(client, file_path(unrelated['resumeId'], first_task['exportId'])), 404, 'RESOURCE_NOT_FOUND')
    report.http('export-missing-csrf', client.request('POST', p2.at(resume_id, '/exports'),
        {'versionId': first['versionId'], 'revision': first['revision']}, csrf=False), 403, 'CSRF_INVALID')
    report.http('export-rejects-client-content', client.request('POST', p2.at(resume_id, '/exports'),
        {'versionId': first['versionId'], 'revision': first['revision'], 'document': document}), 400, 'INVALID_CONTENT')
    report.http('export-missing-revision-does-not-use-latest', client.request('POST', p2.at(resume_id, '/exports'),
        {'versionId': first['versionId'], 'revision': 'missing-revision'}), 404, 'RESOURCE_NOT_FOUND')
    report.http('export-wrong-version-does-not-use-latest', client.request('POST', p2.at(resume_id, '/exports'),
        {'versionId': 'missing-version', 'revision': first['revision']}), 404, 'RESOURCE_NOT_FOUND')

    second_document = copy.deepcopy(document)
    second_document['header']['headline'] = '软件工程本科生｜已保存的第二次修订'
    second = save(client, report, 'save-second-revision', resume_id, second_document, first)
    old_status = report.http('first-export-after-edit', client.request('GET', task_path(resume_id, first_task['exportId'])))
    report.assert_true('old-export-not-current-after-save', old_status['current'] is False and old_status['revision'] == first['revision'])
    report.assert_true('historical-pdf-stays-identical', first_pdf == expect_pdf(report, 'historical-preview',
        binary_response(client, file_path(resume_id, first_task['exportId']))))
    second_task = request_export(client, report, 'second-export', resume_id, second)
    second_task = wait_export(client, report, 'second-export', resume_id, second_task, second)
    second_pdf = expect_pdf(report, 'second-preview', binary_response(client, file_path(resume_id, second_task['exportId'])))
    report.assert_true('second-bytes-match-persisted-digest', sha(second_pdf) == second_task['pdfSha256'])
    inspect_pdf(report, 'changed-content', second_pdf, second_document, state_path.with_name('changed-content.pdf'))
    report.assert_true('new-content-has-new-render-identity', second_task['exportId'] != first_task['exportId']
        and second_task['inputHash'] != first_task['inputHash'] and second_pdf != first_pdf and second_task['current'])
    historical_cached = request_export(client, report, 'historical-cache-request', resume_id, first)
    report.assert_true('historical-cache-preserves-exact-revision', historical_cached['exportId'] == first_task['exportId']
        and historical_cached['current'] is False and historical_cached['revision'] == first['revision'])
    report.http('foreign-historical-status', other.request('GET', task_path(resume_id, first_task['exportId'])),
                404, 'RESOURCE_NOT_FOUND')
    report.http('foreign-historical-cache-request', other.request('POST', p2.at(resume_id, '/exports'),
        {'versionId': first['versionId'], 'revision': first['revision']}), 404, 'RESOURCE_NOT_FOUND')
    expect_denied_file(report, 'foreign-historical-preview', binary_response(other, file_path(resume_id, first_task['exportId'])),
                       404, 'RESOURCE_NOT_FOUND')
    exact_second = report.http('list-exact-second-revision', client.request('GET', list_path(resume_id, second)))
    report.assert_true('filter-does-not-return-earlier-revision', all(t['revision'] == second['revision'] for t in exact_second))

    layout_document = copy.deepcopy(second_document)
    layout_document['layout']['marginMm'] = 17
    third = save(client, report, 'save-new-layout', resume_id, layout_document, second)
    report.assert_true('layout-change-stales-old-pdf', report.http('second-after-layout-change',
        client.request('GET', task_path(resume_id, second_task['exportId'])))['current'] is False)
    third_task = request_export(client, report, 'layout-export', resume_id, third)
    third_task = wait_export(client, report, 'layout-export', resume_id, third_task, third)
    third_pdf = expect_pdf(report, 'layout-preview', binary_response(client, file_path(resume_id, third_task['exportId'])))
    report.assert_true('layout-bytes-match-persisted-digest', sha(third_pdf) == third_task['pdfSha256'])
    inspect_pdf(report, 'changed-layout', third_pdf, layout_document, state_path.with_name('changed-layout.pdf'))
    report.assert_true('layout-is-part-of-render-identity', third_task['inputHash'] != second_task['inputHash'] and third_pdf != second_pdf)

    overflow = json.loads((HERE.parent / 'p1/examples/overflow.json').read_text())
    too_large = save(client, report, 'save-overflow-keeps-editor-content', resume_id, overflow, third)
    failed_task = request_export(client, report, 'overflow-export', resume_id, too_large)
    failed_task = wait_export(client, report, 'overflow-export', resume_id, failed_task, too_large, expected='FAILED')
    report.assert_true('overflow-is-explicit', failed_task['errorCode'] == 'OVERFLOW')
    expect_denied_file(report, 'failed-export-cannot-download',
        binary_response(client, file_path(resume_id, failed_task['exportId'])), 409, 'EXPORT_NOT_READY')
    reloaded = p2.get_view(client, report, 'reload-after-compile-failure', resume_id)
    p2.content_matches(report, 'saved-overflow-survives-failure', reloaded, overflow)
    report.assert_true('old-pdf-preserved-after-failure', third_pdf == expect_pdf(report, 'old-after-failure',
        binary_response(client, file_path(resume_id, third_task['exportId']))))
    report.assert_true('old-pdf-marked-stale-after-failure', report.http('old-state-after-failure',
        client.request('GET', task_path(resume_id, third_task['exportId'])))['current'] is False)
    retry = request_export(client, report, 'explicit-overflow-retry', resume_id, too_large)
    report.assert_true('failed-job-retry-is-new-attempt', retry['exportId'] != failed_task['exportId'])
    retry = wait_export(client, report, 'overflow-retry', resume_id, retry, too_large, expected='FAILED')
    report.assert_true('retry-still-rejects-overflow', retry['errorCode'] == 'OVERFLOW')

    final = save(client, report, 'explicit-shorten-and-save', resume_id, document, too_large)
    final_task = request_export(client, report, 'adjusted-export', resume_id, final)
    final_task = wait_export(client, report, 'adjusted-export', resume_id, final_task, final)
    final_pdf = expect_pdf(report, 'adjusted-preview', binary_response(client, file_path(resume_id, final_task['exportId'])))
    report.assert_true('adjusted-bytes-match-persisted-digest', sha(final_pdf) == final_task['pdfSha256'])
    inspect_pdf(report, 'adjusted', final_pdf, document, state_path.with_name('adjusted.pdf'))
    report.assert_true('adjusted-preview-is-current', final_task['current'])

    for index, resource in enumerate(state['resources']):
        p2.delete(client, report, state, state_path, resource, 'cleanup-resume-' + str(index))
    for number, task in enumerate([first_task, second_task, third_task, failed_task, retry, final_task]):
        report.http('deleted-export-state-' + str(number), client.request('GET', task_path(resume_id, task['exportId'])),
                    404, 'RESOURCE_NOT_FOUND')
        expect_denied_file(report, 'deleted-export-download-' + str(number), binary_response(client, file_path(resume_id, task['exportId'])),
                           404, 'RESOURCE_NOT_FOUND')
    report.http('deleted-export-request-cannot-resurrect', client.request('POST', p2.at(resume_id, '/exports'),
        {'versionId': final['versionId'], 'revision': final['revision']}), 404, 'RESOURCE_NOT_FOUND')
    state['phase'] = 'completed-and-test-resumes-deleted'
    p2.private_json(state_path, state)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--base-url', default='http://127.0.0.1:18083')
    args = parser.parse_args()
    base = p2.loopback_url(args.base_url)
    run_id = datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ-') + secrets.token_hex(4)
    state_path = CACHE / run_id / 'state.json'
    state = {'runId': run_id, 'baseUrl': base, 'phase': 'running',
        'accounts': {key: {'username': 'p3_' + key + '_' + secrets.token_hex(6), 'password': secrets.token_urlsafe(24)}
                     for key in ('owner', 'other')}, 'resources': []}
    p2.private_json(state_path, state)
    report = p2.Report('exports', run_id, state_path.with_name('report.json'))
    report.value.update(stage='P3', scope='Real account/CSRF, MySQL-backed export jobs and real XeLaTeX PDF bytes; fictional input only')
    try:
        run(p2.Client(base), report, state, state_path)
    except Exception as error:
        failure = str(error) if isinstance(error, p2.CheckFailed) else type(error).__name__
        report.finish(False, failure)
        print('FAIL:', failure, '| report:', report.path)
        return 1
    report.finish(True)
    print('PASS: P3 exports | checks:', len(report.value['checks']), '| report:', report.path)
    print('Fictional PDF/PNG artifacts:', state_path.parent)
    return 0


if __name__ == '__main__': raise SystemExit(main())
