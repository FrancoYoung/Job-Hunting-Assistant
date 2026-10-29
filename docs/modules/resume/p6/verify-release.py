#!/usr/bin/env python3
"""P6 real HTTP/process/database acceptance using fictional data only.

prepare -> real backend restart -> restarted -> real MySQL stop -> storage-down
-> MySQL start -> recovered. Runbook describes the operator-controlled transitions.
No model calls or fake successful B/E responses. C has no per-JD cleanup HTTP API;
two synthetic JD records and two snapshots remain under the disabled fixture owner.
Credentials/cookies stay in 0600 files beneath this repository's ignored .cache.
"""
import argparse
import copy
from datetime import datetime, timezone
from http.cookiejar import LWPCookieJar
import importlib.util
import json
import os
from pathlib import Path
import secrets
import subprocess
import sys
import time
from urllib.parse import quote

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
CACHE = ROOT / '.cache/resume-p6/release'
# Reusing prior-stage helpers must not add bytecode artifacts to their directories.
sys.dont_write_bytecode = True
spec = importlib.util.spec_from_file_location('p3', HERE.parent / 'p3/verify-http.py')
p3 = importlib.util.module_from_spec(spec); spec.loader.exec_module(p3)
p2 = p3.p2


def same_snapshot(left, right):
    # C returns its clock precision on insert; MySQL may normalize updatedAt precision.
    return all(left[key] == right[key] for key in ('id', 'revision', 'value'))


def process(report, pid):
    command = subprocess.check_output(['ps', '-p', str(pid), '-o', 'command='], text=True)
    report.assert_true('real-java-backend-process', 'java' in command and 'backend-0.0.1-SNAPSHOT.jar' in command)
    report.value['backendProcessId'] = pid


def admin_login(client, state, report):
    credentials = json.loads(Path(state['adminCredentials']).read_text())
    p2.csrf(client, report, 'admin-csrf-before')
    body = report.http('admin-login', client.request('POST', '/api/account/login', credentials))
    report.assert_true('real-administrator-identity', body['authenticated'] and body['user']['role'] == 'ADMIN')
    p2.csrf(client, report, 'admin-csrf-after')


def clients(state, report):
    owner, other, admin = (p2.Client(state['baseUrl']) for _ in range(3))
    p2.login(owner, state['accounts']['owner'], report, 'owner-login')
    p2.login(other, state['accounts']['other'], report, 'other-login')
    admin_login(admin, state, report)
    return owner, other, admin


def keep_session(client, state, path):
    jar = LWPCookieJar(str(path.with_name('owner.cookies')))
    for cookie in client.cookies: jar.set_cookie(copy.copy(cookie))
    fd = os.open(jar.filename, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600); os.close(fd)
    jar.save(ignore_discard=True, ignore_expires=True)
    state['csrf'] = client.csrf; p2.private_json(path, state)


def resumed_session(state, path):
    client = p2.Client(state['baseUrl'])
    jar = LWPCookieJar(str(path.with_name('owner.cookies'))); jar.load(ignore_discard=True, ignore_expires=True)
    for cookie in jar: client.cookies.set_cookie(copy.copy(cookie))
    client.csrf = state['csrf']; return client


def assert_private(owner, other, admin, state, report):
    rid, saved, export = state['resumeId'], state['saved'], state['export']
    for role, actor in [('other', other), ('admin', admin)]:
        for name, suffix in [('content', ''), ('versions', '/versions'), ('photo-options', '/photo-options'),
                             ('score', '/scores/nonexistent'), ('candidate', '/candidates/nonexistent')]:
            report.http(role + '-no-private-' + name, actor.request('GET', p2.at(rid, suffix)), 404, 'RESOURCE_NOT_FOUND')
        report.http(role + '-cannot-save', actor.request('POST', p2.at(rid, '/save'), state['saveRequest']), 404, 'RESOURCE_NOT_FOUND')
        report.http(role + '-cannot-delete', actor.request('POST', p2.at(rid, '/delete'), {
            'operationId': p2.operation(), 'expectedVersionId': saved['versionId'], 'expectedRevision': saved['revision']}), 404, 'RESOURCE_NOT_FOUND')
        p3.expect_denied_file(report, role + '-cannot-download', p3.binary_response(actor, p3.file_path(rid, export['exportId'], True)), 404, 'RESOURCE_NOT_FOUND')
        report.http(role + '-no-jd', actor.request('GET', '/api/jobs/jd-analyses/' + state['targets'][0]['jd']['id']), 404, 'JOBS_NOT_FOUND')
        report.http(role + '-no-private-target', actor.request('GET', '/api/jobs/target-snapshots/' + state['targets'][0]['snapshot']['id']), 404, 'JOBS_NOT_FOUND')


def prepare(state, path, report, pid):
    process(report, pid); state['preparedPid'] = pid
    owner, other, admin = (p2.Client(state['baseUrl']) for _ in range(3))
    state['ownerId'] = p2.login(owner, state['accounts']['owner'], report, 'owner-register', register=True)
    p2.login(other, state['accounts']['other'], report, 'other-register', register=True)
    admin_login(admin, state, report)
    state['targets'] = []
    for index, (name, skill) in enumerate([('虚构后端实习岗位', 'Java'), ('虚构数据实习岗位', 'SQL')]):
        raw = name + '，参与课程演示项目，要求使用 ' + skill + '，本条仅为联调验收数据。'
        draft = report.http('jd-create-' + str(index), owner.request('POST', '/api/jobs/jd-analyses', {'rawText': raw}))
        posting = {**draft['value']['candidate'], 'title': name, 'responsibilities': '参与课程演示项目', 'requirements': [
            {'id': 'requirement-1', 'key': skill.lower(), 'label': skill, 'group': 'CORE', 'weight': 1,
             'requiredLevel': None, 'sourceQuote': skill, 'learningAdvice': ''}]}
        confirmed = report.http('jd-manual-confirm-' + str(index), owner.request('POST', '/api/jobs/jd-analyses/' + draft['id'] + '/confirm',
            {'baseRevision': draft['revision'], 'value': posting}))
        selection = {'sourceType': 'JD', 'sourceId': draft['id'], 'sourceRevision': confirmed['revision']}
        snapshot = report.http('real-c-target-' + str(index), owner.request('POST', '/api/jobs/target-snapshots', selection))
        repeated = report.http('c-target-idempotent-' + str(index), owner.request('POST', '/api/jobs/target-snapshots', selection))
        report.assert_true('same-c-target-snapshot-' + str(index), same_snapshot(snapshot, repeated))
        state['targets'].append({'jd': confirmed, 'snapshot': snapshot}); p2.private_json(path, state)
    original = state['targets'][0]; edited = copy.deepcopy(original['jd']['value']['candidate']); edited['title'] += '（后续修改）'
    report.http('update-source-jd', owner.request('POST', '/api/jobs/jd-analyses/' + original['jd']['id'] + '/confirm',
        {'baseRevision': original['jd']['revision'], 'value': edited}))
    frozen = report.http('old-target-after-source-change', owner.request('GET', '/api/jobs/target-snapshots/' + original['snapshot']['id']))
    report.assert_true('c-history-remains-frozen', same_snapshot(frozen, original['snapshot']))
    generation = report.http('generation-readiness', owner.request('GET', '/api/resume/v1/generation-capabilities'))
    ai = report.http('ai-readiness', owner.request('GET', '/api/resume/v1/ai-capabilities'))
    report.assert_true('real-b-model-validator-unavailable', not generation['ready'] and not generation['sourceReady'] and not generation['validatorReady'] and not generation['modelReady'])
    report.assert_true('real-e-v1-unavailable', not any(ai[k] for k in ['candidatesReady', 'scoresReady', 'notificationsReady', 'legacyComponentsReady']))
    report.value['readiness'] = {'generation': generation, 'ai': ai, 'realCTargetSnapshots': 2}
    _, draft = p2.create(owner, report, state, path, 'owner', 'P6 虚构重启验收简历'); rid = draft['resumeId']; state['resumeId'] = rid
    for i, target in enumerate(state['targets']):
        report.http('real-target-still-cannot-bypass-b-e-' + str(i), owner.request('POST', p2.at(rid, '/generations'),
            {'operationId': p2.operation(), 'targetId': target['snapshot']['id']}), 503, 'GENERATION_DEPENDENCY_NOT_READY')
    doc = json.loads((HERE.parent / 'p1/examples/special-characters.json').read_text())
    request = p2.save_request(doc, None, None)
    saved = report.http('save-before-restart', owner.request('POST', p2.at(rid, '/save'), request))
    state.update(document=doc, saveRequest=request, saved=saved)
    export = p3.request_export(owner, report, 'pdf-before-restart', rid, saved)
    export = p3.wait_export(owner, report, 'pdf-before-restart', rid, export, saved); state['export'] = export
    pdf = p3.expect_pdf(report, 'download-before-restart', p3.binary_response(owner, p3.file_path(rid, export['exportId'], True)))
    report.assert_true('pdf-matches-persisted-hash', p3.sha(pdf) == export['pdfSha256'])
    p3.inspect_pdf(report, 'p6-special-characters', pdf, doc, path.with_name('restart-stable.pdf'))
    assert_private(owner, other, admin, state, report)
    preview = report.http('real-account-deletion-dependencies', admin.request('GET', '/api/admin/users/' + state['ownerId'] + '/deletion-preview'))
    report.assert_true('full-account-deletion-honestly-blocked', not preview['canDelete'] and preview['blockReason'] == 'DEPENDENCY_NOT_READY'
        and any(not item['ready'] for item in preview['dependencies']))
    report.value['accountDeletionPreview'] = {key: preview[key] for key in ('dependencies', 'canDelete', 'blockReason', 'impactCategories')}
    state['phase'] = 'awaiting-backend-restart'; p2.private_json(path, state)


def restarted(state, path, report, pid):
    report.assert_true('prepare-completed', state['phase'] == 'awaiting-backend-restart')
    process(report, pid); report.assert_true('different-real-backend-process', pid != state['preparedPid'])
    owner, other, admin = clients(state, report); rid = state['resumeId']
    view = report.http('read-after-process-restart', owner.request('GET', p2.at(rid)))
    report.assert_true('exact-saved-revision-survives', view['content']['document'] == state['document'] and view['content']['revision'] == state['saved']['revision'])
    replay = report.http('replay-save-after-restart', owner.request('POST', p2.at(rid, '/save'), state['saveRequest']))
    report.assert_true('original-operation-receipt-survives', replay == state['saved'])
    export = p3.request_export(owner, report, 'replay-export-after-restart', rid, state['saved'])
    report.assert_true('same-export-after-restart', export['exportId'] == state['export']['exportId'] and export['status'] == 'SUCCEEDED')
    pdf = p3.expect_pdf(report, 'pdf-after-restart', p3.binary_response(owner, p3.file_path(rid, export['exportId'], True)))
    report.assert_true('exact-pdf-bytes-survive-restart', pdf == path.with_name('restart-stable.pdf').read_bytes())
    for i, target in enumerate(state['targets']):
        now = report.http('c-target-after-restart-' + str(i), owner.request('GET', '/api/jobs/target-snapshots/' + target['snapshot']['id']))
        report.assert_true('c-snapshot-survives-' + str(i), same_snapshot(now, target['snapshot']))
    assert_private(owner, other, admin, state, report)
    changed = copy.deepcopy(state['document']); changed['header']['headline'] = '虚构数据库故障后重试验收'
    state['faultSave'] = p2.save_request(changed, state['saved']['versionId'], state['saved']['revision'])
    state['phase'] = 'awaiting-mysql-stop'; keep_session(owner, state, path)


def storage_down(state, path, report, pid):
    report.assert_true('restart-stage-completed', state['phase'] == 'awaiting-mysql-stop'); process(report, pid)
    owner = resumed_session(state, path)
    # A revalidates the authenticated principal against MySQL before D is invoked.
    report.http('database-outage-save-fails-closed', owner.request('POST', p2.at(state['resumeId'], '/save'), state['faultSave']), 503, 'ACCOUNT_STORAGE_UNAVAILABLE')
    report.http('database-outage-read-fails-closed', owner.request('GET', p2.at(state['resumeId'])), 503, 'ACCOUNT_STORAGE_UNAVAILABLE')
    state['phase'] = 'awaiting-mysql-start'; p2.private_json(path, state)


def recovered(state, path, report, pid):
    report.assert_true('outage-stage-completed', state['phase'] == 'awaiting-mysql-start'); process(report, pid)
    # MySQL accepting TCP connections does not mean Hikari has replaced every dead connection.
    # Probe an authenticated read, keep transient 503s as evidence, and never retry a write blindly.
    probe = resumed_session(state, path); deadline = time.monotonic() + 30; attempts = 0
    while True:
        response = probe.request('GET', p2.at(state['resumeId'])); attempts += 1
        if response[0] == 200:
            report.http('authenticated-storage-recovered-' + str(attempts), response); break
        report.http('transient-storage-recovery-' + str(attempts), response, 503, 'ACCOUNT_STORAGE_UNAVAILABLE')
        report.assert_true('storage-recovers-within-bounded-wait', time.monotonic() < deadline)
        time.sleep(0.25)
    owner, _, admin = clients(state, report); rid = state['resumeId']
    unchanged = report.http('content-after-database-recovery', owner.request('GET', p2.at(rid)))
    report.assert_true('failed-write-did-not-change-content', unchanged['content']['revision'] == state['saved']['revision'] and unchanged['content']['document'] == state['document'])
    pdf = p3.expect_pdf(report, 'old-pdf-after-database-recovery', p3.binary_response(owner, p3.file_path(rid, state['export']['exportId'], True)))
    report.assert_true('database-outage-did-not-rewrite-pdf', p3.sha(pdf) == state['export']['pdfSha256'])
    receipt = report.http('retry-write-after-database-recovery', owner.request('POST', p2.at(rid, '/save'), state['faultSave']))
    duplicate = report.http('retry-write-only-once', owner.request('POST', p2.at(rid, '/save'), state['faultSave']))
    report.assert_true('fault-retry-is-idempotent', receipt == duplicate and receipt['revision'] != state['saved']['revision'])
    versions = report.http('versions-after-recovery', owner.request('GET', p2.at(rid, '/versions')))
    report.assert_true('manual-retry-did-not-add-version', len(versions) == 1)
    new_export = p3.request_export(owner, report, 'new-export-after-database-recovery', rid, receipt)
    new_export = p3.wait_export(owner, report, 'new-export-after-database-recovery', rid, new_export, receipt)
    new_pdf = p3.expect_pdf(report, 'new-pdf-after-database-recovery', p3.binary_response(owner, p3.file_path(rid, new_export['exportId'], True)))
    report.assert_true('compiler-coordinator-recovers-without-app-restart', p3.sha(new_pdf) == new_export['pdfSha256'] and p3.sha(new_pdf) != state['export']['pdfSha256'])
    p3.inspect_pdf(report, 'p6-database-recovered', new_pdf, state['faultSave']['document'], path.with_name('database-recovered.pdf'))
    for resource in state['resources']:
        if not resource['deleted']: p2.delete(owner, report, state, path, resource, 'cleanup-owned-resume')
    p3.expect_denied_file(report, 'deleted-pdf-unavailable', p3.binary_response(owner, p3.file_path(rid, state['export']['exportId'])), 404, 'RESOURCE_NOT_FOUND')
    users = report.http('find-only-fixture-owner', admin.request('GET', '/api/admin/users?query=' + quote(state['accounts']['owner']['username'])))
    target = next(x for x in users['items'] if x['userId'] == state['ownerId'])
    report.http('disable-fixture-with-retained-c-data', admin.request('PATCH', '/api/admin/users/' + state['ownerId'] + '/status',
        {'status': 'DISABLED', 'expectedVersion': target['rowVersion']}))
    report.http('disabled-fixture-cannot-read-retained-target', owner.request('GET', '/api/jobs/target-snapshots/' + state['targets'][0]['snapshot']['id']), 403, 'ACCOUNT_DISABLED')
    state['phase'] = 'completed-d-cleaned-c-fictional-records-retained'; p2.private_json(path, state)
    report.value['cleanup'] = {'resumeDeleted': True, 'privatePdfRemoved': True, 'fixtureOwnerDisabled': True,
        'retainedSyntheticCRecords': {'jd': 2, 'targetSnapshot': 2}, 'reason': 'No C per-resource HTTP deletion; A full deletion participants incomplete. No cross-module SQL used.'}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('phase', choices=['prepare', 'restarted', 'storage-down', 'recovered'])
    parser.add_argument('--base-url', default='http://127.0.0.1:18083')
    parser.add_argument('--backend-pid', required=True, type=int)
    parser.add_argument('--admin-credentials', type=Path)
    parser.add_argument('--state', type=Path)
    args = parser.parse_args(); base = p2.loopback_url(args.base_url)
    if args.phase == 'prepare':
        if not args.admin_credentials or args.state: parser.error('prepare requires --admin-credentials and creates its own private state')
        credentials = args.admin_credentials.resolve()
        if not credentials.is_relative_to((ROOT / '.cache').resolve()): parser.error('admin credentials must be in ignored repository .cache')
        run_id = datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ-') + secrets.token_hex(4)
        path = CACHE / run_id / 'state.json'
        state = {'runId': run_id, 'baseUrl': base, 'phase': 'preparing', 'adminCredentials': str(credentials), 'resources': [],
            'accounts': {role: {'username': 'p6_' + role + '_' + secrets.token_hex(6), 'password': secrets.token_urlsafe(24)} for role in ['owner', 'other']}}
        p2.private_json(path, state)
    else:
        if not args.state: parser.error('phase requires --state')
        path = args.state.resolve()
        if not path.is_relative_to(CACHE.resolve()): parser.error('state must belong to this repository P6 release cache')
        state = json.loads(path.read_text())
        if state['baseUrl'] != base: parser.error('origin must match saved run')
    report = p2.Report(args.phase, state['runId'], path.with_name(args.phase + '-report.json'))
    report.value.update(stage='P6', scope='Real A/C/D, MySQL, process/database lifecycle and XeLaTeX; B/E/model unavailable; synthetic data only')
    try: {'prepare': prepare, 'restarted': restarted, 'storage-down': storage_down, 'recovered': recovered}[args.phase](state, path, report, args.backend_pid)
    except Exception as error:
        failure = str(error) if isinstance(error, p2.CheckFailed) else type(error).__name__
        report.finish(False, failure); print('FAIL', args.phase, failure, '| private state:', path); return 1
    report.finish(True); print('PASS', args.phase, '| checks:', len(report.value['checks']), '| report:', report.path); print('Private state:', path)
    return 0


if __name__ == '__main__': raise SystemExit(main())
