#!/usr/bin/env node
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { spawnSync } from 'node:child_process';
import { fileURLToPath, pathToFileURL } from 'node:url';

const root = fileURLToPath(new URL('../../../../', import.meta.url));
const modules = [['account', 'A'], ['profile', 'B'], ['jobs', 'C'], ['resume', 'D'], ['ai-tools', 'E']];

// Do not include response bodies, cookies, headers or environment variables in reports.
export function validateApiResponse(status, body, expected) {
  assert.equal(status, expected.status ?? 200, 'Unexpected HTTP status');
  assert.ok(body && typeof body === 'object' && !Array.isArray(body), 'Expected a JSON object');
  assert.equal(body.code, expected.code ?? 'OK', 'Unexpected API code');
  assert.equal(typeof body.message, 'string', 'Missing API message');
  assert.ok(Object.hasOwn(body, 'data'), 'Missing API data');
  if (expected.module) {
    assert.equal(body.data?.module, expected.module, 'Unexpected module');
    assert.equal(body.data?.owner, expected.owner, 'Unexpected module owner');
    assert.ok(typeof body.data?.state === 'string' && body.data.state.trim(), 'Missing module state');
    assert.ok(Array.isArray(body.data?.capabilities), 'Missing module capabilities');
    if (expected.module === 'resume') assert.equal(body.data.state, 'SCAFFOLD', 'P0 must retain resume scaffold state');
    return { module: body.data.module, owner: body.data.owner, state: body.data.state };
  }
  if (expected.health) {
    assert.equal(body.data?.status, 'UP', 'Process is not UP');
    assert.equal(body.data?.scope, 'application-process', 'Health scope changed');
    return { status: body.data.status, scope: body.data.scope };
  }
  assert.equal(body.data, null, 'Denied requests must not expose data');
  return { code: body.code };
}

export function validateFrontendResponse(status, contentType, html) {
  assert.equal(status, 200, 'Frontend did not return HTTP 200');
  assert.match(contentType ?? '', /text\/html/i, 'Frontend did not return HTML');
  assert.match(html, /<div\b[^>]*\bid=["']app["'][^>]*>/i, 'Missing Vue app mount point');
  assert.match(html, /<script\b[^>]*\bsrc=["']\/src\/main\.ts["'][^>]*>/i, 'Missing development app entry');
  return { entry: '/src/main.ts' };
}

function commandValue(command, args, pattern) {
  const result = spawnSync(command, args, { cwd: root, encoding: 'utf8', timeout: 15000 });
  const version = `${result.stdout ?? ''}\n${result.stderr ?? ''}`.match(pattern)?.[1] ?? null;
  return { exitCode: result.status, version };
}

function preflight() {
  const npm = commandValue('npm', ['--version'], /(?:^|\n)(\d+\.\d+\.\d+)/);
  const java = commandValue('java', ['-version'], /version "(\d+(?:\.\d+)*)/);
  const javac = commandValue('javac', ['-version'], /javac (\d+(?:\.\d+)*)/);
  const [major, minor] = process.versions.node.split('.').map(Number);
  return {
    node: { version: process.versions.node, passed: major === 22 && minor >= 12 },
    npm: { ...npm, passed: npm.exitCode === 0 && Number(npm.version?.split('.')[0]) >= 10 },
    java: { ...java, passed: java.exitCode === 0 && java.version?.split('.')[0] === '21' },
    javac: { ...javac, passed: javac.exitCode === 0 && javac.version?.split('.')[0] === '21' },
  };
}

function runCheck(directory, id, command, args, cwd = root) {
  const log = path.join(directory, `${id}.log`);
  const fd = fs.openSync(log, 'wx', 0o600);
  const started = Date.now();
  let result;
  try {
    result = spawnSync(command, args, {
      cwd, stdio: ['ignore', fd, fd], timeout: 20 * 60 * 1000,
      // The caller may set JAVA_HOME, MAVEN_USER_HOME and local Maven options.
      env: process.env,
    });
  } finally { fs.closeSync(fd); }
  const entry = {
    id, command: [command, ...args], exitCode: result.status,
    signal: result.signal, passed: result.status === 0 && !result.error,
    error: result.error?.code ?? null, durationMs: Date.now() - started,
    log: path.relative(root, log),
  };
  console.log(`${entry.passed ? 'PASS' : 'FAIL'} ${id}: ${entry.log}`);
  return entry;
}

async function probe(id, url, expected, method = 'GET') {
  try {
    const response = await fetch(url, {
      method, redirect: 'error', credentials: 'omit', signal: AbortSignal.timeout(5000),
      headers: { Accept: expected.html ? 'text/html' : 'application/json' },
    });
    let evidence;
    if (expected.html) evidence = validateFrontendResponse(response.status, response.headers.get('content-type'), await response.text());
    else {
      let body;
      try { body = await response.json(); } catch { throw new Error('Response is not valid JSON'); }
      evidence = validateApiResponse(response.status, body, expected);
    }
    console.log(`PASS ${id}`);
    return { id, url, method, passed: true, httpStatus: response.status, evidence };
  } catch (error) {
    // AssertionError.message can contain actual data. Keep only the supplied label.
    const reason = error instanceof assert.AssertionError ? error.message.split('\n')[0] :
      error.name === 'TimeoutError' ? 'HTTP timeout after 5000 ms' :
      error.message === 'Response is not valid JSON' ? error.message : 'HTTP request failed';
    console.log(`FAIL ${id}: ${reason}`);
    return { id, url, method, passed: false, error: reason };
  }
}

async function runHttp() {
  const results = [await probe('frontend-html', 'http://127.0.0.1:5173/', { html: true })];
  for (const [label, origin] of [['backend', 'http://127.0.0.1:8080'], ['proxy', 'http://127.0.0.1:5173']]) {
    results.push(await probe(`${label}-health`, `${origin}/api/health`, { health: true }));
    for (const [module, owner] of modules) {
      results.push(await probe(`${label}-${module}`, `${origin}/api/${module}/status`, { module, owner }));
    }
    results.push(await probe(`${label}-anonymous-private`, `${origin}/api/resume/private`, { status: 401, code: 'UNAUTHENTICATED' }));
    results.push(await probe(`${label}-missing-csrf`, `${origin}/api/resume/save`, { status: 403, code: 'CSRF_INVALID' }, 'POST'));
  }
  return results;
}

async function main() {
  const mode = process.argv[2];
  if (!['checks', 'http'].includes(mode) || process.argv.length !== 3) {
    console.error('Usage: node docs/modules/resume/p0/verify-baseline.mjs <checks|http>');
    process.exitCode = 2;
    return;
  }
  const runs = path.join(root, '.cache/resume-p0/runs');
  fs.mkdirSync(runs, { recursive: true });
  const directory = fs.mkdtempSync(path.join(runs, `${new Date().toISOString().replaceAll(':', '-')}-${mode}-`));
  fs.chmodSync(directory, 0o700);
  const environment = preflight();
  for (const [name, result] of Object.entries(environment)) console.log(`${result.passed ? 'PASS' : 'FAIL'} ${name}: ${result.version ?? 'unavailable'}`);
  const git = spawnSync('git', ['rev-parse', 'HEAD'], { cwd: root, encoding: 'utf8', timeout: 15000 });
  const gitHead = git.status === 0 ? git.stdout.trim() : null;
  const results = mode === 'http' ? await runHttp() : [
    runCheck(directory, 'repository-check', 'npm', ['run', 'check']),
    runCheck(directory, 'member-d-ownership', process.execPath, ['scripts/ownership.mjs', '--member', 'D', '--base', 'main']),
    runCheck(directory, 'frontend-build', 'npm', ['--prefix', 'frontend', 'run', 'build']),
    runCheck(directory, 'frontend-test', 'npm', ['--prefix', 'frontend', 'test']),
    runCheck(directory, 'backend-verify', 'bash', ['mvnw', '-B', 'verify'], path.join(root, 'backend')),
  ];
  const report = {
    schemaVersion: 1, mode, generatedAt: new Date().toISOString(), gitHead,
    environment, results,
    passed: gitHead !== null && Object.values(environment).every(item => item.passed) && results.every(item => item.passed),
    limitations: mode === 'http' ? [
      'HTTP checks cover public diagnostic responses, the Vite proxy and anonymous rejection only.',
      'Health reports process liveness, not database readiness. Record MySQL startup and SQL evidence separately.',
      'No authenticated resume CRUD, PDF or cross-module business acceptance is claimed.',
    ] : ['Build and test success does not establish MySQL or business acceptance. Run HTTP and database checks separately.'],
  };
  const reportPath = path.join(directory, 'report.json');
  fs.writeFileSync(reportPath, JSON.stringify(report, null, 2) + '\n', { mode: 0o600 });
  console.log(`${report.passed ? 'PASS' : 'FAIL'} ${mode}: ${path.relative(root, reportPath)}`);
  process.exitCode = report.passed ? 0 : 1;
}

if (process.argv[1] && import.meta.url === pathToFileURL(path.resolve(process.argv[1])).href) {
  main().catch(error => { console.error(error.message); process.exitCode = 1; });
}
