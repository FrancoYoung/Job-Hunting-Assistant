#!/usr/bin/env node
/** P5 acceptance against real local services with E v1 candidate/score/photo providers unavailable.
 * Run: RESUME_BROWSER_BASE=http://127.0.0.1:5175 node docs/modules/resume/p5/verify-browser.mjs
 * Uses real registration, capability, save, and XeLaTeX endpoints; no route mocks.
 * A passing run proves candidate/score/photo unavailable-state handling and manual PDF regression only.
 */
import assert from 'node:assert/strict'
import { createHash, randomBytes } from 'node:crypto'
import { createRequire } from 'node:module'
import { mkdir, readFile, writeFile } from 'node:fs/promises'
import { dirname, join, resolve } from 'node:path'
import { homedir } from 'node:os'
import { fileURLToPath } from 'node:url'

const require = createRequire(import.meta.url)
let playwright
try { playwright = require(process.env.RESUME_PLAYWRIGHT_MODULE || 'playwright') }
catch (cause) {
  if (process.env.RESUME_PLAYWRIGHT_MODULE) throw cause
  playwright = require(join(homedir(), '.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules/playwright'))
}
const root = resolve(dirname(fileURLToPath(import.meta.url)), '../../../..')
const output = join(root, '.cache/resume-p5/browser')
const base = new URL(process.env.RESUME_BROWSER_BASE || 'http://127.0.0.1:5175')
assert(['127.0.0.1', 'localhost', '[::1]'].includes(base.hostname), 'Only a loopback test service is allowed')
const username = `p5ui_${Date.now().toString(36)}_${randomBytes(3).toString('hex')}`
const password = `P5 fictional ${randomBytes(18).toString('hex')}`
const scrub = value => String(value).replaceAll(username, '[test-account]').replaceAll(password, '[redacted]')
const hash = bytes => createHash('sha256').update(bytes).digest('hex')
const report = { startedAt: new Date().toISOString(), base: base.origin, browser: '', mockedRequests: false,
  fictionalManualData: true, realAiGenerationVerified: false, realCandidateScorePhotoVerified: false, aiMutationRequests: [], legacyAiRequests: [], checks: [], screenshots: [],
  pageErrors: [], consoleErrors: [], consoleErrorLocations: [], failedResources: [], generationPosts: 0, passed: false }
await mkdir(output, { recursive: true })
let stage = 'launch', browser, page, context
const responses = [], previews = []
function pass(name, details = {}) { report.checks.push({ name, passed: true, ...details }); process.stdout.write(`PASS ${name}\n`) }
async function visible(locator, timeout = 30000) { await locator.waitFor({ state: 'visible', timeout }) }
async function shot(name) {
  const path = join(output, `${name}.png`)
  await page.evaluate(() => window.scrollTo(0, 0))
  await page.waitForTimeout(150)
  await page.screenshot({ path, fullPage: true, mask: [page.locator('.identity-name'), page.locator('#account-username'), page.locator('#account-password'), page.locator('#account-confirm-password')], maskColor: '#cddbd8' })
  report.screenshots.push({ name, path: `.cache/resume-p5/browser/${name}.png` })
}
async function mutation(action, endpoint, expectedStatus = 200) {
  const waiting = page.waitForResponse(response => new URL(response.url()).pathname.endsWith(endpoint) && response.request().method() === 'POST')
  await action()
  const response = await waiting, envelope = await response.json()
  assert.equal(response.status(), expectedStatus); assert.equal(envelope.code, 'OK')
  return { data: envelope.data, request: response.request().postDataJSON() }
}
async function get(path) {
  const response = await context.request.get(new URL(path, base).href)
  assert.equal(response.status(), 200)
  const body = await response.json(); assert.equal(body.code, 'OK'); return body.data
}
async function previewReady() {
  const deadline = Date.now() + 180000
  while (Date.now() < deadline) {
    const src = await page.locator('iframe[title="简历 PDF 预览"]').getAttribute('src').catch(() => null)
    const text = await page.locator('.resume-preview').innerText()
    if (src?.startsWith('blob:') && text.includes('PDF 已生成') && !text.includes('当前显示旧预览')) return
    await page.waitForTimeout(250)
  }
  throw new Error('Timed out waiting for the real current-revision PDF preview')
}

try {
  browser = await playwright.chromium.launch({ executablePath: process.env.CHROME_EXECUTABLE || '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome', headless: true })
  report.browser = await browser.version()
  context = await browser.newContext({ viewport: { width: 1440, height: 1000 }, acceptDownloads: true, locale: 'zh-CN' })
  page = await context.newPage(); page.setDefaultTimeout(30000)
  page.on('pageerror', error => report.pageErrors.push(scrub(error.message)))
  page.on('console', message => {
    if (message.type() === 'error') {
      report.consoleErrors.push(scrub(message.text()))
      report.consoleErrorLocations.push({ message: scrub(message.text()), location: message.location() })
    }
  })
  page.on('request', request => {
    const path = new URL(request.url()).pathname
    if (path.startsWith('/api/ai-tools/')) report.legacyAiRequests.push(path)
    if (request.method() === 'POST' && /\/generations$/.test(path)) report.generationPosts++
    if (request.method() === 'POST' && /\/resumes\/[^/]+\/(candidates|scores|photo|exports\/candidates)(\/|$)/.test(path)) report.aiMutationRequests.push(path)
  })
  page.on('response', response => {
    const task = (async () => {
      const url = new URL(response.url())
      if (response.status() >= 400) report.failedResources.push({ path: url.pathname, status: response.status() })
      if (response.status() === 200 && /\/exports\/[^/]+\/file$/.test(url.pathname)) {
        const bytes = await response.body()
        assert.equal(bytes.subarray(0, 5).toString(), '%PDF-')
        assert((response.headers()['cache-control'] || '').includes('no-store'))
        previews.push({ sha256: hash(bytes), bytes: bytes.length, download: url.searchParams.get('download') === 'true' })
      }
    })().catch(error => report.pageErrors.push(`response-audit: ${scrub(error.message)}`))
    responses.push(task)
  })

  stage = 'real-registration-and-empty-draft'
  await page.goto(new URL('/resumes', base).href)
  await page.waitForURL(url => url.pathname === '/account')
  await page.getByRole('button', { name: '注册', exact: true }).click()
  await page.getByLabel('用户名', { exact: true }).fill(username)
  await page.getByLabel('密码', { exact: true }).fill(password)
  await page.getByLabel('确认密码', { exact: true }).fill(password)
  await page.getByRole('button', { name: '注册并登录', exact: true }).click()
  await page.waitForURL(url => url.pathname === '/resumes')
  await page.getByLabel('新简历名称', { exact: true }).fill('P5 手工回归验收简历')
  await mutation(() => page.getByRole('button', { name: '新建空简历', exact: true }).click(), '/api/resume/v1/resumes', 201)
  await page.waitForURL(url => url.pathname === '/resumes/editor' && url.searchParams.has('id'))
  const id = new URL(page.url()).searchParams.get('id')
  await visible(page.getByLabel('姓名', { exact: true }))
  assert.equal(await page.getByLabel('姓名', { exact: true }).inputValue(), '')
  pass(stage, { fabricatedDefaultBiography: false })

  stage = 'real-dependency-unavailable-panel'
  await visible(page.getByText('定向生成暂不可用', { exact: true }))
  const capability = await get('/api/resume/v1/generation-capabilities')
  assert.equal(capability.sourceReady, false); assert.equal(capability.modelReady, false)
  assert.equal(capability.validatorReady, false); assert.equal(capability.ready, false)
  assert.equal(capability.blockers.length, 3)
  await page.getByLabel('生成使用的岗位目标 ID', { exact: true }).fill('p5-unavailable-target')
  assert.equal(await page.getByRole('button', { name: '按岗位生成中文简历', exact: true }).isDisabled(), true)
  await visible(page.getByText('可继续使用下方表单手动编辑、保存和生成 PDF。', { exact: true }))
  await page.getByRole('button', { name: '检查服务状态', exact: true }).click()
  await visible(page.getByRole('button', { name: '检查服务状态', exact: true }))
  assert.equal(await page.getByLabel('生成使用的岗位目标 ID', { exact: true }).inputValue(), 'p5-unavailable-target')
  report.capabilities = capability
  pass(stage, { disabledGeneration: true, targetInputRetained: true, manualEditorAvailable: true })
  await shot('01-generation-unavailable')

  stage = 'manual-draft-protection'
  await page.getByLabel('姓名', { exact: true }).fill('林知远')
  await page.getByLabel('求职方向 / 个人定位', { exact: true }).fill('软件工程 · P5 手工回归验收')
  await page.getByLabel('模块标题 1', { exact: true }).fill('课程实践')
  await page.getByLabel('条目名称 1-1', { exact: true }).fill('简历手工编辑实践')
  await page.getByLabel('描述 1-1-1', { exact: true }).fill('这是一份虚构验收数据，用于验证生成依赖尚未就绪时，手工保存与单页 PDF 导出仍可正常使用。')
  await visible(page.getByText('你已有未保存的手动输入。首次生成仅用于空草稿；可先保存手动内容，或另建一份空简历。', { exact: true }))
  assert.equal(await page.getByRole('button', { name: '按岗位生成中文简历', exact: true }).isDisabled(), true)
  pass(stage, { unsavedInputPreserved: true })
  await shot('02-manual-input-retained')

  stage = 'real-manual-save-and-pdf'
  let saved = await mutation(() => page.getByRole('button', { name: '保存并更新预览', exact: true }).click(), '/save')
  assert.deepEqual(Object.keys(saved.request).sort(), ['document', 'expectedRevision', 'expectedVersionId', 'operationId'])
  await visible(page.getByText('所有修改已保存', { exact: true }))
  await previewReady()
  const stored = await get(`/api/resume/v1/resumes/${encodeURIComponent(id)}`)
  assert.equal(stored.content.document.header.name, '林知远'); assert.equal(stored.content.revision, saved.data.revision)
  assert.equal(await page.getByRole('region', { name: '中文岗位定向生成', exact: true }).count(), 0)
  assert.equal(await page.getByRole('button', { name: '按岗位生成中文简历', exact: true }).count(), 0)
  stage = 'real-ai-and-photo-unavailable'
  const aiPanel = page.getByRole('region', { name: 'AI 候选与评分', exact: true })
  const photoPanel = page.getByRole('region', { name: '简历照片', exact: true })
  await visible(aiPanel); await visible(photoPanel)
  const aiCapabilities = await get('/api/resume/v1/ai-capabilities')
  assert.equal(aiCapabilities.candidatesReady, false); assert.equal(aiCapabilities.scoresReady, false)
  assert.equal(aiCapabilities.notificationsReady, false); assert.equal(aiCapabilities.legacyComponentsReady, false)
  const photoOptions = await get(`/api/resume/v1/resumes/${encodeURIComponent(id)}/photo-options`)
  assert.equal(photoOptions.ready, false); assert.deepEqual(photoOptions.items, [])
  await visible(aiPanel.getByText('AI 服务尚未提供适配当前简历的接口。候选与评分暂不可用，仍可手动编辑、保存和导出。', { exact: true }))
  await visible(photoPanel.getByText('照片服务尚未提供可用于简历的可信资产，暂不能添加照片。已有内容可继续编辑和导出。', { exact: true }))
  assert.equal(await aiPanel.getByRole('button', { name: '生成或重试本次候选', exact: true }).isDisabled(), true)
  assert.equal(await aiPanel.getByRole('button', { name: '评分或重试本次请求', exact: true }).isDisabled(), true)
  assert.equal(await photoPanel.getByRole('button', { name: '应用照片并保存', exact: true }).count(), 0)
  await page.getByLabel('简历优化需求', { exact: true }).fill('精简已有职责，不新增事实（虚构验收输入）')
  await aiPanel.getByRole('button', { name: '检查 AI 服务', exact: true }).click()
  await visible(aiPanel.getByRole('button', { name: '检查 AI 服务', exact: true }))
  assert.equal(await page.getByLabel('简历优化需求', { exact: true }).inputValue(), '精简已有职责，不新增事实（虚构验收输入）')
  await visible(aiPanel.getByText('正文包含手工新增或改写的内容，尚未通过事实库确认。质量评分不会将其标记为已确认事实；生成候选前需先核实。', { exact: true }))
  await aiPanel.screenshot({ path: join(output, '04-ai-unavailable.png') })
  await photoPanel.screenshot({ path: join(output, '05-photo-unavailable.png') })
  report.screenshots.push({ name: '04-ai-unavailable', path: '.cache/resume-p5/browser/04-ai-unavailable.png' }, { name: '05-photo-unavailable', path: '.cache/resume-p5/browser/05-photo-unavailable.png' })
  report.aiCapabilities = aiCapabilities; report.photoOptions = photoOptions
  pass(stage, { candidateAndScoreDisabled: true, noPhotoApplication: true, requestInputRetained: true, manualFactsRemainUnverified: true })

  stage = 'manual-editing-after-ai-unavailability'
  await page.getByLabel('求职方向 / 个人定位', { exact: true }).fill('软件工程 · P5 AI 不可用后继续手工编辑')
  await visible(aiPanel.getByText('有未保存内容或正在保存，先完成保存再进行 AI 操作；已有评分对当前输入已过期。', { exact: true }))
  const previousRevision = saved.data.revision
  saved = await mutation(() => page.getByRole('button', { name: '保存并更新预览', exact: true }).click(), '/save')
  await visible(page.getByText('所有修改已保存', { exact: true })); await previewReady()
  assert.notEqual(saved.data.revision, previousRevision)
  assert.equal((await get(`/api/resume/v1/resumes/${encodeURIComponent(id)}`)).content.document.header.headline, '软件工程 · P5 AI 不可用后继续手工编辑')
  assert.equal(await page.getByLabel('简历优化需求', { exact: true }).inputValue(), '精简已有职责，不新增事实（虚构验收输入）')
  await visible(photoPanel.getByText('照片服务尚未提供可用于简历的可信资产，暂不能添加照片。已有内容可继续编辑和导出。', { exact: true }))
  assert.equal(report.aiMutationRequests.length, 0); assert.equal(report.legacyAiRequests.length, 0)
  pass(stage, { subsequentManualRevisionSaved: true, photoAvailabilityReloaded: true, noUnavailableAiMutation: true, legacyComponentsNeverMounted: true })

  await page.locator('.resume-preview').scrollIntoViewIfNeeded(); await page.waitForTimeout(1500)
  await shot('03-manual-pdf-ready')
  const downloading = page.waitForEvent('download')
  await page.getByRole('button', { name: '下载 PDF', exact: true }).click()
  const item = await downloading, path = join(output, 'manual-regression.pdf')
  assert.equal(await item.failure(), null); await item.saveAs(path)
  const bytes = await readFile(path); assert.equal(bytes.subarray(0, 5).toString(), '%PDF-')
  await Promise.all(responses)
  assert(previews.some(value => !value.download && value.sha256 === hash(bytes)))
  const exports = await get(`/api/resume/v1/resumes/${encodeURIComponent(id)}/exports?${new URLSearchParams({ versionId: saved.data.versionId, revision: saved.data.revision })}`)
  const exported = exports.find(value => value.status === 'SUCCEEDED' && value.scope === 'SAVED' && value.versionId === saved.data.versionId && value.revision === saved.data.revision && value.pdfSha256 === hash(bytes))
  assert(exported, 'Downloaded PDF must belong to the exact saved revision')
  report.export = { exportId: exported.exportId, versionId: exported.versionId, revision: exported.revision, status: exported.status, scope: exported.scope, pdfSha256: exported.pdfSha256 }
  report.download = { path: '.cache/resume-p5/browser/manual-regression.pdf', bytes: bytes.length, sha256: hash(bytes), matchesPreview: true }
  pass('real-manual-save-and-pdf', { revision: saved.data.revision, savedContentHidesFirstGeneration: true, authenticatedPdf: true })

  stage = 'reload-and-no-generation-request'
  await page.reload(); await visible(page.getByLabel('姓名', { exact: true })); await previewReady()
  assert.equal(await page.getByLabel('姓名', { exact: true }).inputValue(), '林知远')
  assert.equal(await page.getByRole('region', { name: '中文岗位定向生成', exact: true }).count(), 0)
  assert.equal(report.generationPosts, 0); assert.equal(report.aiMutationRequests.length, 0); assert.equal(report.legacyAiRequests.length, 0)
  pass(stage, { noAiContentSubmitted: true, savedContentPersists: true })

  stage = 'test-resume-cleanup'
  await page.getByRole('link', { name: '返回列表', exact: true }).click()
  await page.waitForURL(url => url.pathname === '/resumes')
  const card = page.locator('.resume-list article').filter({ has: page.getByRole('heading', { name: 'P5 手工回归验收简历', exact: true }) })
  await card.getByRole('button', { name: '删除', exact: true }).click()
  await mutation(() => card.getByRole('button', { name: '确认删除整份简历', exact: true }).click(), '/delete')
  await visible(page.getByRole('heading', { name: '从一份空简历开始', exact: true }))
  pass(stage, { fictionalTestResumeDeleted: true })
  await Promise.all(responses)
  assert.equal(report.pageErrors.length, 0, 'No unhandled browser errors')
  report.passed = true
} catch (error) {
  report.failure = { stage, message: scrub(error.stack || error.message).slice(0, 6000) }
  if (page) await shot('failure').catch(() => {})
  process.stderr.write(`FAIL ${stage}: ${scrub(error.message)}\n`); process.exitCode = 1
} finally {
  await browser?.close()
  report.completedAt = new Date().toISOString()
  await writeFile(join(output, 'verification.json'), JSON.stringify(report, null, 2) + '\n', { mode: 0o600 })
  process.stdout.write(`Browser result: ${report.passed ? 'PASS' : 'FAIL'}; ${report.checks.length} checks; .cache/resume-p5/browser/verification.json\n`)
}
