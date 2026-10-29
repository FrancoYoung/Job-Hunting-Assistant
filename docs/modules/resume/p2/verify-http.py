#!/usr/bin/env python3
"""P2 real-login HTTP acceptance; uses only fictional data and Python's standard library.

From the repository root, with the mysql-profile backend already running:
  python3 docs/modules/resume/p2/verify-http.py run --base-url http://127.0.0.1:18082
  # Operator must actually stop/start the backend process, then use the printed state path:
  python3 docs/modules/resume/p2/verify-http.py restart-check --state .cache/resume-p2/http/<run>/state.json

The runner never starts/stops servers and cannot itself prove a process restart.
Keep the operator's before/after process evidence beside these reports. Credentials and
expected content digests are private (0600); cookies and response bodies are never logged.
A failed check exits nonzero, preserves private cleanup state, and emits a safe report.
"""
from __future__ import annotations

import argparse
import concurrent.futures
import copy
from datetime import datetime, timezone
import hashlib
from http.cookiejar import CookieJar
import json
import os
from pathlib import Path
import re
import secrets
import threading
from urllib.error import HTTPError, URLError
from urllib.parse import quote, urlsplit
from urllib.request import build_opener, HTTPCookieProcessor, HTTPRedirectHandler, ProxyHandler, Request
import uuid

ROOT = Path(__file__).resolve().parents[4]
PREFIX = '/api/resume/v1/resumes'
CACHE = ROOT / '.cache/resume-p2/http'
MAX_RESPONSE = 2 * 1024 * 1024


def utc_now():
    return datetime.now(timezone.utc).isoformat()


def digest(value):
    # Local acceptance comparison only; this is not the production resume-json-v1 protocol.
    return hashlib.sha256(json.dumps(value, ensure_ascii=False, sort_keys=True,
                                     separators=(',', ':')).encode()).hexdigest()


def operation():
    return 'http-' + uuid.uuid4().hex


def private_json(path, value):
    path.parent.mkdir(parents=True, mode=0o700, exist_ok=True)
    path.parent.chmod(0o700)
    temporary = path.with_name(path.name + '.tmp')
    fd = os.open(temporary, os.O_CREAT | os.O_WRONLY | os.O_TRUNC, 0o600)
    with os.fdopen(fd, 'w', encoding='utf-8') as output:
        json.dump(value, output, ensure_ascii=False, indent=2)
        output.write('\n')
    temporary.chmod(0o600)
    os.replace(temporary, path)


def loopback_url(value):
    parts = urlsplit(value)
    if (parts.scheme not in ('http', 'https') or parts.hostname not in ('127.0.0.1', 'localhost', '::1')
            or parts.username is not None or parts.password is not None
            or parts.path not in ('', '/') or parts.query or parts.fragment):
        raise ValueError('Only an explicit loopback HTTP(S) origin is accepted')
    _ = parts.port
    return value.rstrip('/')


class CheckFailed(RuntimeError):
    pass


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, request, response, code, message, headers, new_url):
        return None


class Client:
    def __init__(self, base):
        self.base = loopback_url(base)
        self.cookies = CookieJar()
        self.opener = build_opener(ProxyHandler({}), HTTPCookieProcessor(self.cookies), NoRedirect())
        self.csrf = None

    def clone(self):
        # Separate cookie containers and HTTP handlers, sharing only the authenticated
        # session identity, allow concurrent requests without mutating one CookieJar.
        other = Client(self.base)
        for cookie in self.cookies:
            other.cookies.set_cookie(copy.copy(cookie))
        other.csrf = copy.deepcopy(self.csrf)
        return other

    def request(self, method, path, body=None, *, csrf=True, raw=None):
        headers = {'Accept': 'application/json'}
        payload = None
        if raw is not None or body is not None:
            headers['Content-Type'] = 'application/json'
            payload = raw.encode() if raw is not None else json.dumps(body, ensure_ascii=False).encode()
        if method not in ('GET', 'HEAD') and csrf and self.csrf:
            headers[self.csrf['headerName']] = self.csrf['token']
        request = Request(self.base + path, data=payload, headers=headers, method=method)
        try:
            response = self.opener.open(request, timeout=20)
        except HTTPError as error:
            response = error
        except (URLError, TimeoutError, OSError):
            raise CheckFailed('transport-failure') from None
        with response:
            status = response.code
            body_bytes = response.read(MAX_RESPONSE + 1)
        envelope = None
        if len(body_bytes) <= MAX_RESPONSE:
            try:
                envelope = json.loads(body_bytes)
            except (ValueError, UnicodeError):
                pass
        return status, envelope


class Report:
    def __init__(self, phase, run_id, path):
        self.path = path
        self.value = {'stage': 'P2', 'phase': phase, 'runId': run_id, 'startedAt': utc_now(),
                      'scope': 'real loopback HTTP with real account/CSRF and fictional resume data',
                      'passed': False, 'checks': []}
        if phase == 'restart-check':
            self.value['restartEvidence'] = 'Backend process restart is performed and evidenced by the operator.'

    def assert_true(self, check_id, condition):
        self.value['checks'].append({'id': check_id, 'kind': 'assertion', 'passed': bool(condition)})
        if not condition:
            raise CheckFailed(check_id)

    def http(self, check_id, response, status=200, code='OK'):
        actual_status, envelope = response
        valid = (isinstance(envelope, dict) and set(envelope) == {'code', 'message', 'data'}
                 and isinstance(envelope.get('message'), str))
        actual_code = envelope.get('code') if isinstance(envelope, dict) else None
        safe_code = (actual_code if isinstance(actual_code, str)
                     and re.fullmatch(r'[A-Z0-9_]{1,80}', actual_code) else 'INVALID_ENVELOPE')
        passed = valid and actual_status == status and actual_code == code
        if code != 'OK':
            passed = passed and envelope.get('data') is None
        self.value['checks'].append({'id': check_id, 'kind': 'http', 'expectedStatus': status,
            'expectedCode': code, 'actualStatus': actual_status, 'actualCode': safe_code, 'passed': bool(passed)})
        if not passed:
            raise CheckFailed(check_id)
        return envelope['data']

    def finish(self, success, failure=None):
        self.value['passed'] = success
        self.value['finishedAt'] = utc_now()
        if failure:
            self.value['failure'] = failure
        private_json(self.path, self.value)


def csrf(client, report, label):
    token = report.http(label, client.request('GET', '/api/account/csrf'))
    report.assert_true(label + '-shape', isinstance(token, dict)
        and isinstance(token.get('token'), str) and bool(token['token'])
        and token.get('headerName') in ('X-CSRF-TOKEN', 'X-XSRF-TOKEN'))
    client.csrf = token


def login(client, credentials, report, label, register=False):
    csrf(client, report, label + '-csrf-before')
    endpoint = '/api/account/register' if register else '/api/account/login'
    result = report.http(label, client.request('POST', endpoint, credentials), 201 if register else 200)
    report.assert_true(label + '-identity', isinstance(result, dict)
        and isinstance(result.get('user'), dict) and result['user'].get('role') == 'STUDENT'
        and isinstance(result['user'].get('userId'), str) and bool(result['user']['userId']))
    if not result.get('authenticated'):
        if not register:
            raise CheckFailed(label + '-session-not-established')
        return login(client, credentials, report, label + '-explicit-login')
    csrf(client, report, label + '-csrf-after')
    return result['user']['userId']


def at(resume_id, suffix=''):
    return PREFIX + '/' + quote(resume_id, safe='') + suffix


def revision_path(resume_id, version_id, revision):
    return at(resume_id, '/versions/' + quote(version_id, safe='') + '?revision=' + quote(revision, safe=''))


def save_request(content, version, revision):
    return {'operationId': operation(), 'expectedVersionId': version, 'expectedRevision': revision,
            'document': content}


def get_view(client, report, label, resume_id):
    result = report.http(label, client.request('GET', at(resume_id)))
    report.assert_true(label + '-shape', isinstance(result, dict) and set(result) == {'resume', 'content'}
                       and isinstance(result['resume'], dict) and result['resume'].get('resumeId') == resume_id)
    return result


def content_matches(report, label, view, expected):
    report.assert_true(label, isinstance(view['content'], dict)
        and view['content'].get('document') == expected and view['content'].get('basis') is None
        and view['content'].get('versionId') == view['resume']['currentVersionId']
        and view['content'].get('revision') == view['resume']['currentRevision'])


def create(client, report, state, state_path, who, title):
    request = {'operationId': operation(), 'title': title}
    receipt = report.http(who + '-create', client.request('POST', PREFIX, request), 201)
    report.assert_true(who + '-empty-receipt', receipt.get('versionId') is None and receipt.get('revision') is None
        and receipt.get('operationId') == request['operationId'] and isinstance(receipt.get('resumeId'), str))
    state['resources'].append({'account': who, 'resumeId': receipt['resumeId'], 'deleted': False})
    private_json(state_path, state)
    return request, receipt


def delete(client, report, state, state_path, resource, label):
    view = get_view(client, report, label + '-before', resource['resumeId'])
    request = {'operationId': operation(), 'expectedVersionId': view['resume']['currentVersionId'],
               'expectedRevision': view['resume']['currentRevision']}
    receipt = report.http(label, client.request('POST', at(resource['resumeId'], '/delete'), request))
    replay = report.http(label + '-repeat', client.request('POST', at(resource['resumeId'], '/delete'), request))
    report.assert_true(label + '-repeat-receipt', replay == receipt)
    report.http(label + '-absent', client.request('GET', at(resource['resumeId'])), 404, 'RESOURCE_NOT_FOUND')
    resource['deleted'] = True
    private_json(state_path, state)


def run(client, report, state, state_path):
    owner_credentials = state['accounts']['owner']
    other_credentials = state['accounts']['other']
    owner_id = login(client, owner_credentials, report, 'owner-register', register=True)
    other = Client(client.base)
    other_id = login(other, other_credentials, report, 'other-register', register=True)
    report.assert_true('distinct-real-accounts', owner_id != other_id)
    anonymous = Client(client.base)
    report.http('anonymous-list', anonymous.request('GET', PREFIX), 401, 'UNAUTHENTICATED')
    report.http('missing-csrf', client.request('POST', PREFIX,
        {'operationId': operation(), 'title': '应拒绝的无令牌请求'}, csrf=False), 403, 'CSRF_INVALID')
    for field in ('ownerUserId', 'owner', 'userId'):
        body = {'operationId': operation(), 'title': '应拒绝的归属字段', field: other_id}
        report.http('reject-client-' + field, client.request('POST', PREFIX, body), 400, 'INVALID_CONTENT')
    initial_list = report.http('list-after-invalid-creates', client.request('GET', PREFIX))
    report.assert_true('invalid-creates-made-no-resumes', initial_list == [])

    create_body, created = create(client, report, state, state_path, 'owner', 'P2 虚构简历')
    resume_id = created['resumeId']
    replay = report.http('create-repeat', client.request('POST', PREFIX, create_body), 201)
    report.assert_true('create-repeat-receipt', replay == created)
    empty = get_view(client, report, 'empty-draft', resume_id)
    report.assert_true('empty-draft-has-no-content', empty['content'] is None
        and empty['resume']['currentVersionId'] is None and empty['resume']['currentRevision'] is None)
    report.assert_true('empty-draft-has-no-versions', report.http('empty-versions',
        client.request('GET', at(resume_id, '/versions'))) == [])

    document = json.loads((ROOT / 'docs/modules/resume/p1/examples/standard.json').read_text())
    first_request = save_request(document, None, None)
    first = report.http('first-save', client.request('POST', at(resume_id, '/save'), first_request))
    first_view = get_view(client, report, 'read-first-save', resume_id)
    content_matches(report, 'first-save-content', first_view, document)
    report.assert_true('owner-from-authentication', first_view['content']['ownerUserId'] == owner_id)
    original_revision = first_view['content']
    first_version, first_revision = first['versionId'], first['revision']

    report.http('logout', client.request('POST', '/api/account/logout', {}))
    client = Client(client.base)
    login(client, owner_credentials, report, 'owner-relogin')
    reread = get_view(client, report, 'read-after-relogin', resume_id)
    report.assert_true('relogin-preserves-all-content', reread == first_view)

    title = 'P2 重命名后的虚构简历'
    report.http('rename', client.request('POST', at(resume_id, '/rename'),
        {'operationId': operation(), 'title': title}))
    renamed = get_view(client, report, 'read-renamed', resume_id)
    report.assert_true('rename-keeps-content', renamed['resume']['title'] == title and renamed['content'] == original_revision)
    second_document = copy.deepcopy(document)
    second_document['header']['headline'] = '软件工程本科生｜手动修订验收'
    second_request = save_request(second_document, first_version, first_revision)
    second = report.http('second-save', client.request('POST', at(resume_id, '/save'), second_request))
    report.assert_true('manual-save-revises-same-version', second['versionId'] == first_version and second['revision'] != first_revision)
    second_view = get_view(client, report, 'read-second-save', resume_id)
    content_matches(report, 'second-save-content', second_view, second_document)
    unchanged = report.http('save-unchanged-content', client.request('POST', at(resume_id, '/save'),
        save_request(second_document, first_version, second['revision'])))
    report.assert_true('unchanged-save-reuses-revision', unchanged['versionId'] == first_version
        and unchanged['revision'] == second['revision'])
    replay = report.http('old-successful-operation-repeat', client.request('POST', at(resume_id, '/save'), first_request))
    report.assert_true('repeat-returns-original-receipt', replay == first)
    changed_retry = copy.deepcopy(first_request)
    changed_retry['document'] = second_document
    report.http('same-operation-different-content', client.request('POST', at(resume_id, '/save'), changed_retry),
                409, 'IDEMPOTENCY_CONFLICT')
    report.http('stale-manual-save', client.request('POST', at(resume_id, '/save'),
        save_request(document, first_version, first_revision)), 409, 'REVISION_CONFLICT')
    invalid_owner = save_request(document, first_version, second['revision'])
    invalid_owner['ownerUserId'] = other_id
    report.http('save-rejects-client-owner', client.request('POST', at(resume_id, '/save'), invalid_owner), 400, 'INVALID_CONTENT')

    restore_request = {'operationId': operation(), 'sourceVersionId': first_version, 'sourceRevision': first_revision,
                       'expectedVersionId': first_version, 'expectedRevision': second['revision']}
    restored = report.http('restore-old-revision', client.request('POST', at(resume_id, '/restore'), restore_request))
    report.assert_true('restore-creates-new-version', restored['versionId'] != first_version)
    restored_view = get_view(client, report, 'read-restored', resume_id)
    content_matches(report, 'restored-content', restored_view, document)
    versions = report.http('versions-after-restore', client.request('GET', at(resume_id, '/versions')))
    report.assert_true('restore-preserves-original-version', len(versions) == 2
        and {row['versionId'] for row in versions} == {first_version, restored['versionId']})
    original_read = report.http('read-original-history', client.request('GET', revision_path(resume_id, first_version, first_revision)))
    second_read = report.http('read-second-history', client.request('GET', revision_path(resume_id, first_version, second['revision'])))
    report.assert_true('both-historical-revisions-preserved', original_read == original_revision and second_read == second_view['content'])
    restored_replay = report.http('restore-repeat', client.request('POST', at(resume_id, '/restore'), restore_request))
    report.assert_true('restore-repeat-receipt', restored_replay == restored)

    copied = report.http('copy-old-revision', client.request('POST', at(resume_id, '/copy'),
        {'operationId': operation(), 'title': 'P2 独立副本', 'sourceVersionId': first_version, 'sourceRevision': first_revision}))
    copy_id = copied['resumeId']
    copy_resource = {'account': 'owner', 'resumeId': copy_id, 'deleted': False}
    state['resources'].append(copy_resource)
    private_json(state_path, state)
    report.assert_true('copy-distinct-identity', copy_id != resume_id and copied['versionId'] != first_version)
    copied_view = get_view(client, report, 'read-copy', copy_id)
    content_matches(report, 'copy-uses-selected-revision', copied_view, document)
    copy_versions = report.http('copy-versions', client.request('GET', at(copy_id, '/versions')))
    report.assert_true('copy-has-only-first-version', len(copy_versions) == 1 and len(versions) == 2)
    report.http('copy-does-not-import-original-revision', client.request('GET',
        revision_path(copy_id, copied['versionId'], second['revision'])), 404, 'RESOURCE_NOT_FOUND')
    changed_copy = copy.deepcopy(document)
    changed_copy['header']['name'] = '副本虚构姓名'
    report.http('edit-copy', client.request('POST', at(copy_id, '/save'),
        save_request(changed_copy, copied['versionId'], copied['revision'])))
    unaffected = get_view(client, report, 'original-after-copy-edit', resume_id)
    report.assert_true('copy-edit-is-independent', unaffected == restored_view)

    barrier = threading.Barrier(2)
    race_documents, race_clients = [], [client.clone(), client.clone()]
    for number in (1, 2):
        candidate = copy.deepcopy(document)
        candidate['header']['headline'] = '软件工程本科生｜并发修订 ' + str(number)
        race_documents.append(candidate)
    def concurrent_save(index):
        barrier.wait(timeout=10)
        return race_clients[index].request('POST', at(resume_id, '/save'),
            save_request(race_documents[index], restored['versionId'], restored['revision']))
    with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool:
        futures = [pool.submit(concurrent_save, index) for index in range(2)]
        responses = [future.result(timeout=30) for future in futures]
    report.assert_true('race-one-success-one-conflict', sorted(response[0] for response in responses) == [200, 409])
    winner = next(index for index, response in enumerate(responses) if response[0] == 200)
    report.http('race-winner', responses[winner])
    report.http('race-loser', responses[1 - winner], 409, 'REVISION_CONFLICT')
    race_view = get_view(client, report, 'read-after-race', resume_id)
    content_matches(report, 'race-does-not-lose-winning-write', race_view, race_documents[winner])

    _, other_created = create(other, report, state, state_path, 'other', 'P2 另一学生的虚构简历')
    other_id_resume = other_created['resumeId']
    other_list = report.http('other-list', other.request('GET', PREFIX))
    report.assert_true('list-is-owner-scoped', {row['resumeId'] for row in other_list} == {other_id_resume})
    report.http('foreign-resume', other.request('GET', at(resume_id)), 404, 'RESOURCE_NOT_FOUND')
    report.http('foreign-version-list', other.request('GET', at(resume_id, '/versions')), 404, 'RESOURCE_NOT_FOUND')
    report.http('foreign-version', other.request('GET', revision_path(resume_id, first_version, first_revision)), 404, 'RESOURCE_NOT_FOUND')
    report.http('swapped-version-parent', other.request('GET', revision_path(other_id_resume, first_version, first_revision)), 404, 'RESOURCE_NOT_FOUND')
    unknown_task = 'unknown-task-' + uuid.uuid4().hex
    report.http('foreign-task-parent', other.request('GET', at(resume_id, '/tasks/' + unknown_task)), 404, 'RESOURCE_NOT_FOUND')
    report.http('unknown-task', other.request('GET', at(other_id_resume, '/tasks/' + unknown_task)), 404, 'RESOURCE_NOT_FOUND')
    # P2 has no browser endpoint for manufacturing a trusted task/candidate. Real existing-task
    # ownership and late completion are separately exercised by the MySQL service tests.
    report.http('foreign-candidate-confirm', other.request('POST', at(resume_id, '/candidates/confirm'),
        {'taskId': unknown_task}), 404, 'RESOURCE_NOT_FOUND')
    report.http('foreign-save', other.request('POST', at(resume_id, '/save'),
        save_request(document, race_view['resume']['currentVersionId'], race_view['resume']['currentRevision'])),
        404, 'RESOURCE_NOT_FOUND')
    report.http('unimplemented-file-download', client.request('GET', at(resume_id, '/files/not-created')),
                404, 'RESOURCE_NOT_FOUND')
    report.http('unimplemented-global-file-download', client.request('GET', '/api/resume/v1/files/not-created'),
                404, 'RESOURCE_NOT_FOUND')

    delete(client, report, state, state_path, copy_resource, 'delete-copy')
    report.http('late-save-cannot-revive-deleted-copy', client.request('POST', at(copy_id, '/save'),
        save_request(document, copied['versionId'], copied['revision'])), 404, 'RESOURCE_NOT_FOUND')
    other_resource = next(row for row in state['resources'] if row['resumeId'] == other_id_resume)
    delete(other, report, state, state_path, other_resource, 'delete-other-empty-draft')
    live_list = report.http('owner-final-list', client.request('GET', PREFIX))
    report.assert_true('one-resume-left-for-restart', {row['resumeId'] for row in live_list} == {resume_id})
    final_view = get_view(client, report, 'before-process-restart', resume_id)
    final_versions = report.http('versions-before-process-restart', client.request('GET', at(resume_id, '/versions')))
    state['expected'] = {'resumeId': resume_id, 'viewSha256': digest(final_view), 'versionsSha256': digest(final_versions),
        'title': final_view['resume']['title'], 'versionId': final_view['resume']['currentVersionId'],
        'revision': final_view['resume']['currentRevision'], 'historicalRevisions': [
            {'versionId': first_version, 'revision': first_revision, 'sha256': digest(original_revision)},
            {'versionId': first_version, 'revision': second['revision'], 'sha256': digest(second_view['content'])}]}
    state['phase'] = 'awaiting-real-process-restart'
    private_json(state_path, state)


def restart_check(client, report, state, state_path):
    report.assert_true('previous-run-completed', state.get('phase') == 'awaiting-real-process-restart'
                       and isinstance(state.get('expected'), dict))
    login(client, state['accounts']['owner'], report, 'fresh-login-after-operator-restart')
    expected = state['expected']
    view = get_view(client, report, 'read-after-operator-restart', expected['resumeId'])
    report.assert_true('entire-saved-state-survives', digest(view) == expected['viewSha256'])
    report.assert_true('title-version-revision-survive', view['resume']['title'] == expected['title']
        and view['resume']['currentVersionId'] == expected['versionId']
        and view['resume']['currentRevision'] == expected['revision'])
    versions = report.http('versions-after-operator-restart', client.request('GET', at(expected['resumeId'], '/versions')))
    report.assert_true('version-history-survives', digest(versions) == expected['versionsSha256'])
    for index, historical in enumerate(expected['historicalRevisions'], 1):
        content = report.http('historical-revision-after-restart-' + str(index), client.request('GET',
            revision_path(expected['resumeId'], historical['versionId'], historical['revision'])))
        report.assert_true('historical-content-survives-' + str(index), digest(content) == historical['sha256'])
    remaining = [row for row in state['resources'] if not row['deleted']]
    report.assert_true('only-expected-resume-remains', len(remaining) == 1
        and remaining[0]['resumeId'] == expected['resumeId'] and remaining[0]['account'] == 'owner')
    delete(client, report, state, state_path, remaining[0], 'cleanup-restart-resume')
    report.assert_true('owner-cleaned', report.http('owner-list-after-cleanup', client.request('GET', PREFIX)) == [])
    other = Client(client.base)
    login(other, state['accounts']['other'], report, 'other-login-after-restart')
    report.assert_true('other-cleaned', report.http('other-list-after-cleanup', other.request('GET', PREFIX)) == [])
    state['phase'] = 'restart-verified-and-resumes-cleaned'
    state['completedAt'] = utc_now()
    private_json(state_path, state)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('phase', choices=['run', 'restart-check'])
    parser.add_argument('--base-url', help='Loopback origin, default http://127.0.0.1:18082; restart-check reuses state origin')
    parser.add_argument('--state', type=Path, help='Private state.json path printed by run; required for restart-check')
    args = parser.parse_args()
    if args.phase == 'run':
        if args.state:
            parser.error('run creates a fresh private state; --state is only for restart-check')
        run_id = datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ-') + secrets.token_hex(4)
        base = loopback_url(args.base_url or 'http://127.0.0.1:18082')
        state_path = CACHE / run_id / 'state.json'
        state = {'runId': run_id, 'baseUrl': base, 'createdAt': utc_now(), 'phase': 'running',
                 'accounts': {key: {'username': 'p2_' + key + '_' + secrets.token_hex(6),
                                   'password': secrets.token_urlsafe(24)} for key in ('owner', 'other')}, 'resources': []}
        private_json(state_path, state)
    else:
        if not args.state:
            parser.error('restart-check requires --state from a completed run')
        state_path = args.state.resolve()
        if not state_path.is_relative_to(CACHE.resolve()):
            parser.error('state must be inside this repository .cache/resume-p2/http directory')
        state = json.loads(state_path.read_text(encoding='utf-8'))
        base = loopback_url(args.base_url or state['baseUrl'])
        if base != state['baseUrl']:
            parser.error('restart-check origin must match the original run')
    report = Report(args.phase, state['runId'], state_path.with_name(args.phase + '-report.json'))
    try:
        client = Client(base)
        (run if args.phase == 'run' else restart_check)(client, report, state, state_path)
    except Exception as error:
        # Never print arbitrary exception/HTTP response text: it could contain private input.
        failure = str(error) if isinstance(error, CheckFailed) else type(error).__name__
        report.finish(False, failure)
        print('FAIL:', failure, '| report:', report.path)
        print('Private state retained for inspection/cleanup:', state_path)
        return 1
    report.finish(True)
    print('PASS:', args.phase, '| checks:', len(report.value['checks']), '| report:', report.path)
    print('Private state:', state_path)
    if args.phase == 'run':
        print('Next: actually restart the backend process, then execute restart-check with this --state path.')
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
