#!/usr/bin/env python3
"""P5 real loopback HTTP acceptance with E v1 providers absent; never inject fake E into the server."""
import argparse
from datetime import datetime, timezone
import importlib.util
import json
from pathlib import Path
import secrets

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[3]
spec = importlib.util.spec_from_file_location('p2_http', HERE.parent / 'p2/verify-http.py')
p2 = importlib.util.module_from_spec(spec)
spec.loader.exec_module(p2)


def run(base, report, state, path):
    owner, other, anonymous = (p2.Client(base) for _ in range(3))
    p2.login(owner, state['accounts']['owner'], report, 'owner-register', register=True)
    p2.login(other, state['accounts']['other'], report, 'other-register', register=True)
    capability = '/api/resume/v1/ai-capabilities'
    report.http('anonymous-capabilities', anonymous.request('GET', capability), 401, 'UNAUTHENTICATED')
    p2.csrf(anonymous, report, 'anonymous-valid-csrf-is-not-authentication')
    capabilities = report.http('real-capabilities', owner.request('GET', capability))
    report.assert_true('e-v1-unavailable-honestly', all(not capabilities[key] for key in
        ('candidatesReady', 'scoresReady', 'notificationsReady', 'legacyComponentsReady')) and bool(capabilities['blockers']))
    _, draft = p2.create(owner, report, state, path, 'owner', 'P5 虚构验收草稿')
    resume = draft['resumeId']
    document = json.loads((HERE.parent / 'p1/examples/standard.json').read_text())
    saved = report.http('manual-save', owner.request('POST', p2.at(resume, '/save'), p2.save_request(document, None, None)))
    common = {'operationId': p2.operation(), 'expectedVersionId': saved['versionId'], 'expectedRevision': saved['revision']}
    candidate = {**common, 'message': '仅调整已确认事实的表达，不添加经历'}
    score = {**common, 'operationId': p2.operation()}
    photo = {**common, 'operationId': p2.operation(), 'assetId': 'fictional-photo', 'expectedSha256': 'a' * 64}
    for kind, command, unavailable in [('candidates', candidate, 'AI_DEPENDENCY_NOT_READY'),
                                     ('scores', score, 'AI_DEPENDENCY_NOT_READY'), ('photo', photo, 'PHOTO_DEPENDENCY_NOT_READY')]:
        endpoint = p2.at(resume, '/' + kind)
        report.http(kind + '-anonymous', anonymous.request('POST', endpoint, command), 401, 'UNAUTHENTICATED')
        report.http(kind + '-no-csrf', owner.request('POST', endpoint, command, csrf=False), 403, 'CSRF_INVALID')
        report.http(kind + '-foreign', other.request('POST', endpoint, command), 404, 'RESOURCE_NOT_FOUND')
        for attempt in range(2):
            report.http(kind + '-unavailable-' + str(attempt), owner.request('POST', endpoint, command), 503, unavailable)
        for name in ('ownerUserId', 'validation', 'passed', 'document', 'report', 'bytes', 'url'):
            report.http(kind + '-reject-' + name, owner.request('POST', endpoint, {**command, name: True}), 400, 'INVALID_CONTENT')
        report.http(kind + '-body-limit', owner.request('POST', endpoint, raw=' ' * (512 * 1024 + 1)), 413, 'REQUEST_TOO_LARGE')
    report.http('candidate-duplicate-key', owner.request('POST', p2.at(resume, '/candidates'),
        raw='{"operationId":"a","operationId":"b","expectedVersionId":"v","expectedRevision":"r","message":"x"}'), 400, 'INVALID_CONTENT')
    missing_hash = dict(photo); missing_hash.pop('expectedSha256')
    report.http('photo-requires-selected-sha', owner.request('POST', p2.at(resume, '/photo'), missing_hash), 400, 'INVALID_CONTENT')
    options = report.http('photo-options-unavailable', owner.request('GET', p2.at(resume, '/photo-options')))
    report.assert_true('no-fake-photo-options', options == {'ready': False, 'items': []})
    report.http('foreign-photo-options', other.request('GET', p2.at(resume, '/photo-options')), 404, 'RESOURCE_NOT_FOUND')
    preview = p2.at(resume, '/photo-options/fictional-photo/file')
    report.http('photo-preview-missing-sha', owner.request('GET', preview), 400, 'INVALID_CONTENT')
    report.http('photo-preview-invalid-sha', owner.request('GET', preview + '?sha256=bad'), 400, 'INVALID_CONTENT')
    report.http('photo-preview-unavailable', owner.request('GET', preview + '?sha256=' + 'a' * 64), 503, 'PHOTO_DEPENDENCY_NOT_READY')
    report.http('foreign-photo-preview', other.request('GET', preview + '?sha256=' + 'a' * 64), 404, 'RESOURCE_NOT_FOUND')
    task = 'fictional-untrusted-task'
    for suffix in ('/candidates/' + task, '/scores/' + task, '/candidates/' + task + '/notification'):
        report.http('missing-' + suffix, owner.request('GET', p2.at(resume, suffix)), 404, 'RESOURCE_NOT_FOUND')
        report.http('foreign-' + suffix, other.request('GET', p2.at(resume, suffix)), 404, 'RESOURCE_NOT_FOUND')
    for action in ('confirm', 'abandon'):
        endpoint = p2.at(resume, '/candidates/' + action)
        report.http('missing-candidate-' + action, owner.request('POST', endpoint, {'taskId': task}), 404, 'RESOURCE_NOT_FOUND')
        report.http('reject-forged-evidence-' + action, owner.request('POST', endpoint, {'taskId': task, 'validationPassed': True}), 400, 'INVALID_CONTENT')
    report.http('no-untrusted-candidate-preview', owner.request('POST', p2.at(resume, '/exports/candidates/' + task)), 404, 'RESOURCE_NOT_FOUND')
    report.http('no-fake-notification', owner.request('POST', p2.at(resume, '/candidates/' + task + '/notification/retry')), 404, 'RESOURCE_NOT_FOUND')
    after = report.http('unchanged-content', owner.request('GET', p2.at(resume)))
    report.assert_true('no-ai-or-photo-mutation', after['content']['document'] == document and after['content']['revision'] == saved['revision'])
    versions = report.http('unchanged-versions', owner.request('GET', p2.at(resume, '/versions')))
    report.assert_true('only-manual-version', len(versions) == 1)
    for index, resource in enumerate(state['resources']):
        p2.delete(owner, report, state, path, resource, 'cleanup-resume-' + str(index))
    report.http('deleted-photo-options', owner.request('GET', p2.at(resume, '/photo-options')), 404, 'RESOURCE_NOT_FOUND')
    report.http('deleted-candidate-request', owner.request('POST', p2.at(resume, '/candidates'), candidate), 404, 'RESOURCE_NOT_FOUND')
    state['phase'] = 'completed-and-test-resumes-deleted'; p2.private_json(path, state)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--base-url', default='http://127.0.0.1:18083')
    base = p2.loopback_url(parser.parse_args().base_url)
    run_id = datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ-') + secrets.token_hex(4)
    path = ROOT / '.cache/resume-p5/http' / run_id / 'state.json'
    state = {'runId': run_id, 'baseUrl': base, 'phase': 'running', 'resources': [], 'accounts': {
        role: {'username': 'p5_' + role + '_' + secrets.token_hex(6), 'password': secrets.token_urlsafe(24)} for role in ('owner', 'other')}}
    p2.private_json(path, state)
    report = p2.Report('p5-real-dependency-denial-and-authorization', run_id, path.with_name('report.json'))
    report.value.update(stage='P5', scope='Real A/CSRF/MySQL; no E v1 provider; manual content and fail-closed paths only')
    try:
        run(base, report, state, path)
    except Exception as error:
        failure = str(error) if isinstance(error, p2.CheckFailed) else type(error).__name__
        report.finish(False, failure); print('FAIL:', failure, '| report:', report.path); return 1
    report.finish(True)
    print('PASS: P5 actual unavailable E HTTP | checks:', len(report.value['checks']), '| report:', report.path)
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
