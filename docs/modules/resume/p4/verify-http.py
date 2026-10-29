#!/usr/bin/env python3
"""P4 actual unavailable-dependency HTTP acceptance (no injected model/validator).
Run against the dedicated loopback mysql-profile server without a model key:
  python3 docs/modules/resume/p4/verify-http.py --base-url http://127.0.0.1:18083
Fictional users; private cleanup state only in .cache, no credentials in reports.
"""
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
    capability = '/api/resume/v1/generation-capabilities'
    report.http('anonymous-capabilities', anonymous.request('GET', capability), 401, 'UNAUTHENTICATED')
    capabilities = report.http('real-capabilities', owner.request('GET', capability))
    report.assert_true('actual-dependencies-not-ready', not capabilities['ready'] and not capabilities['sourceReady']
                       and not capabilities['validatorReady'] and not capabilities['modelReady'] and len(capabilities['blockers']) == 3)
    _, draft = p2.create(owner, report, state, path, 'owner', 'P4 虚构空草稿')
    resume = draft['resumeId']
    endpoint = p2.at(resume, '/generations')
    body = {'operationId': p2.operation(), 'targetId': 'fictional-target-not-loaded'}
    report.http('no-csrf', owner.request('POST', endpoint, body, csrf=False), 403, 'CSRF_INVALID')
    report.http('foreign-generate', other.request('POST', endpoint, body), 404, 'RESOURCE_NOT_FOUND')
    report.http('foreign-status', other.request('GET', endpoint + '/fictional-task'), 404, 'RESOURCE_NOT_FOUND')
    report.http('anonymous-status', anonymous.request('GET', endpoint + '/fictional-task'), 401, 'UNAUTHENTICATED')
    for name in ('ownerUserId', 'document', 'basis', 'validation', 'passed'):
        report.http('reject-browser-' + name, owner.request('POST', endpoint, {**body, name: True}), 400, 'INVALID_CONTENT')
    for label, value in [('missing-target', {'operationId': body['operationId']}),
                         ('blank-target', {**body, 'targetId': ''}), ('number-operation', {**body, 'operationId': 123})]:
        report.http(label, owner.request('POST', endpoint, value), 400, 'INVALID_CONTENT')
    report.http('duplicate-key', owner.request('POST', endpoint, raw='{"operationId":"a","operationId":"b","targetId":"x"}'), 400, 'INVALID_CONTENT')
    report.http('bounded-request-body', owner.request('POST', endpoint, raw=' ' * (512 * 1024 + 1)), 413, 'REQUEST_TOO_LARGE')
    for attempt in range(2):
        report.http('unavailable-attempt-' + str(attempt), owner.request('POST', endpoint, body), 503, 'GENERATION_DEPENDENCY_NOT_READY')
    view = report.http('empty-draft-after-denial', owner.request('GET', p2.at(resume)))
    report.assert_true('denied-ai-wrote-no-content', view['content'] is None)
    versions = report.http('versions-after-denial', owner.request('GET', p2.at(resume, '/versions')))
    report.assert_true('denied-ai-wrote-no-versions', versions == [])
    document = json.loads((HERE.parent / 'p1/examples/standard.json').read_text())
    saved = report.http('manual-save-still-works', owner.request('POST', p2.at(resume, '/save'), p2.save_request(document, None, None)))
    report.http('existing-content-cannot-bypass-candidate-confirmation', owner.request('POST', endpoint,
                {'operationId': p2.operation(), 'targetId': body['targetId']}), 409, 'GENERATION_REQUIRES_EMPTY_RESUME')
    after = report.http('read-manual-after-generation-denial', owner.request('GET', p2.at(resume)))
    report.assert_true('manual-content-remains-identical', after['content']['document'] == document
                       and after['content']['revision'] == saved['revision'])
    for index, resource in enumerate(state['resources']):
        p2.delete(owner, report, state, path, resource, 'cleanup-resume-' + str(index))
    report.http('deleted-cannot-regenerate', owner.request('POST', endpoint, body), 404, 'RESOURCE_NOT_FOUND')
    state['phase'] = 'completed-and-test-resumes-deleted'
    p2.private_json(path, state)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--base-url', default='http://127.0.0.1:18083')
    args = parser.parse_args()
    base = p2.loopback_url(args.base_url)
    run_id = datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ-') + secrets.token_hex(4)
    path = ROOT / '.cache/resume-p4/http' / run_id / 'state.json'
    state = {'runId': run_id, 'baseUrl': base, 'phase': 'running', 'resources': [],
             'accounts': {role: {'username': 'p4_' + role + '_' + secrets.token_hex(6), 'password': secrets.token_urlsafe(24)}
                          for role in ('owner', 'other')}}
    p2.private_json(path, state)
    report = p2.Report('dependency-denial-and-authorization', run_id, path.with_name('report.json'))
    report.value.update(stage='P4', scope='Real account/CSRF/MySQL; current B/E/model unavailable; no successful AI claim')
    try:
        run(base, report, state, path)
    except Exception as error:
        failure = str(error) if isinstance(error, p2.CheckFailed) else type(error).__name__
        report.finish(False, failure)
        print('FAIL:', failure, '| report:', report.path)
        return 1
    report.finish(True)
    print('PASS: P4 actual dependency denial | checks:', len(report.value['checks']), '| report:', report.path)
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
