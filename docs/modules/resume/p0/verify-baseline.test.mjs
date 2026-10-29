import assert from 'node:assert/strict';
import { test } from 'node:test';
import { validateApiResponse, validateFrontendResponse } from './verify-baseline.mjs';

const status = (changes = {}) => ({
  code: 'OK', message: 'success',
  data: { module: 'resume', owner: 'D', state: 'SCAFFOLD', capabilities: [], ...changes },
});
const expected = { module: 'resume', owner: 'D' };

test('diagnostic success requires correct module, owner and P0 state', () => {
  assert.deepEqual(validateApiResponse(200, status(), expected), { module: 'resume', owner: 'D', state: 'SCAFFOLD' });
  for (const changes of [{ module: 'jobs' }, { owner: 'C' }, { state: 'READY' }, { state: '' }, { capabilities: null }]) {
    assert.throws(() => validateApiResponse(200, status(changes), expected));
  }
});

test('successful JSON cannot mask failed HTTP or API status', () => {
  assert.throws(() => validateApiResponse(503, status(), expected));
  assert.throws(() => validateApiResponse(200, { ...status(), code: 'NOT_IMPLEMENTED' }, expected));
});

test('invalid JSON shapes and incomplete envelopes fail', () => {
  for (const body of [null, [], '<html>Unavailable</html>', { code: 'OK' }, { ...status(), message: undefined }]) {
    assert.throws(() => validateApiResponse(200, body, expected));
  }
});

test('other modules may expose a non-scaffold state', () => {
  assert.equal(validateApiResponse(200, status({ module: 'account', owner: 'A', state: 'READY' }), { module: 'account', owner: 'A' }).state, 'READY');
});

test('health must identify process liveness, without assuming database readiness', () => {
  const health = { code: 'OK', message: 'success', data: { status: 'UP', scope: 'application-process' } };
  assert.equal(validateApiResponse(200, health, { health: true }).scope, 'application-process');
  assert.throws(() => validateApiResponse(200, { ...health, data: { status: 'UP', scope: 'database' } }, { health: true }));
  assert.throws(() => validateApiResponse(200, { ...health, data: { status: 'DOWN', scope: 'application-process' } }, { health: true }));
});

test('anonymous rejection must have the expected HTTP code and no returned private data', () => {
  const denied = { code: 'UNAUTHENTICATED', message: 'Please log in', data: null };
  const rejection = { status: 401, code: 'UNAUTHENTICATED' };
  assert.deepEqual(validateApiResponse(401, denied, rejection), { code: 'UNAUTHENTICATED' });
  assert.throws(() => validateApiResponse(200, denied, rejection));
  assert.throws(() => validateApiResponse(401, { ...denied, data: { private: true } }, rejection));
  assert.throws(() => validateApiResponse(403, denied, { status: 403, code: 'CSRF_INVALID' }));
});

test('frontend requires the actual development app entry, not a generic HTTP 200 error page', () => {
  const html = '<div id="app"></div><script type="module" src="/src/main.ts"></script>';
  assert.deepEqual(validateFrontendResponse(200, 'text/html; charset=utf-8', html), { entry: '/src/main.ts' });
  assert.throws(() => validateFrontendResponse(502, 'text/html', html));
  assert.throws(() => validateFrontendResponse(200, 'application/json', html));
  assert.throws(() => validateFrontendResponse(200, 'text/html', '<html>Proxy unavailable</html>'));
  assert.throws(() => validateFrontendResponse(200, 'text/html', '<div id="app"></div>'));
});
