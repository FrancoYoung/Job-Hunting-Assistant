#!/usr/bin/env node
/** P6 final browser regression against the real local MySQL/XeLaTeX service.
 * Inherits P3 CRUD/history/PDF checks and P5 unavailable-provider boundaries.
 * One real save response is delayed, another dropped after verified server commit.
 * These are transport faults, never fabricated business responses.
 * Run: RESUME_BROWSER_BASE=http://127.0.0.1:5175 node docs/modules/resume/p6/verify-browser.mjs
 * Uses installed Playwright (or Codex's bundled Playwright) and system Chrome.
 * No credentials, cookies or storage state are written to artifacts; real E flows remain unverified.
 */
import assert from 'node:assert/strict'
import { randomBytes, createHash } from 'node:crypto'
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
const output = join(root, '.cache/resume-p6/browser')
const base = new URL(process.env.RESUME_BROWSER_BASE || 'http://127.0.0.1:5175')
assert(['127.0.0.1', 'localhost', '[::1]'].includes(base.hostname), 'Only a loopback test service is allowed')
const username = `p6ui_${Date.now().toString(36)}_${randomBytes(3).toString('hex')}`
const password = `P6 fictional ${randomBytes(18).toString('hex')}`
const scrub = value => String(value).replaceAll(username, '[test-account]').replaceAll(password, '[redacted]')
const hash = bytes => createHash('sha256').update(bytes).digest('hex')
const report = { startedAt: new Date().toISOString(), base: base.origin, browser: '', mockedRequests: false,
  fictionalData: true, realAiGenerationVerified: false, realCandidateScorePhotoVerified: false,
  inheritedSuites: [{ source: '../p3/verify-browser.mjs', scope: 'Real CRUD, structured edits, version restore, delayed real response, overflow and PDF regression' }, { source: '../p5/verify-browser.mjs', scope: 'Real unavailable candidate/score/photo providers and manual fact warnings' }],
  aiMutationRequests: [], legacyAiRequests: [], transportFaults: [], checks: [], screenshots: [], downloads: [], consoleErrors: [], consoleErrorLocations: [], failedResources: [], pageErrors: [], passed: false }
await mkdir(output, { recursive: true })
let stage = 'launch', browser, page, context
const pdfs = new Map(), exports = new Map(), responses = []
function pass(name, details = {}) { report.checks.push({ name, passed: true, ...details }); process.stdout.write(`PASS ${name}\n`) }
async function until(action, predicate, label, timeout = 30000) {
  const deadline = Date.now() + timeout
  while (Date.now() < deadline) {
    const value = await action()
    if (predicate(value)) return value
    await new Promise(resolve => setTimeout(resolve, 200))
  }
  throw new Error(`Timed out: ${label}`)
}
async function visible(locator, timeout = 30000) { await locator.waitFor({ state: 'visible', timeout }) }
async function shot(name, focusPdf = false) {
  if (focusPdf) {
    // Chrome's PDF viewer can defer painting when its iframe is below the viewport.
    await page.locator('.resume-preview').scrollIntoViewIfNeeded()
    await page.waitForTimeout(1500)
  }
  await page.evaluate(() => window.scrollTo(0, 0)); await page.waitForTimeout(150)
  const path = join(output, `${name}.png`)
  await page.screenshot({ path, fullPage: true, mask: [page.locator('.identity-name'), page.locator('#account-username'), page.locator('#account-password'), page.locator('#account-confirm-password')], maskColor: '#cddbd8' })
  report.screenshots.push({ name, path: `.cache/resume-p6/browser/${name}.png` })
  if (focusPdf) {
    await page.locator('.resume-preview').screenshot({ path: join(output, `${name}-detail.png`) })
    report.screenshots.push({ name: `${name}-detail`, path: `.cache/resume-p6/browser/${name}-detail.png` })
  }
}
async function body(id) {
  const response = await context.request.get(new URL(`/api/resume/v1/resumes/${encodeURIComponent(id)}`, base).href)
  assert.equal(response.status(), 200); const value = await response.json(); assert.equal(value.code, 'OK'); return value.data
}
async function mutation(action, endpoint, expectedStatus = 200) {
  const responseTask = page.waitForResponse(response => new URL(response.url()).pathname.endsWith(endpoint) && response.request().method() === 'POST')
  await action()
  const response = await responseTask, envelope = await response.json()
  assert.equal(response.status(), expectedStatus, `Mutation ${endpoint} HTTP status`)
  assert.equal(envelope.code, 'OK', `Mutation ${endpoint} code`)
  return { data: envelope.data, request: response.request().postDataJSON() }
}
async function saved() { await visible(page.getByText('所有修改已保存', { exact: true })) }
async function previewReady() {
  await until(async () => ({ src: await page.locator('iframe[title="简历 PDF 预览"]').getAttribute('src').catch(() => null), text: await page.locator('.resume-preview').innerText() }),
    value => value.src?.startsWith('blob:') && value.text.includes('PDF 已生成') && !value.text.includes('当前显示旧预览'), 'current PDF preview', 180000)
  const src = await page.locator('iframe[title="简历 PDF 预览"]').getAttribute('src')
  assert(src?.startsWith('blob:')); return src
}
async function download(name) {
  const event = page.waitForEvent('download')
  await page.getByRole('button', { name: '下载 PDF', exact: true }).click()
  const item = await event, path = join(output, `${name}.pdf`)
  assert.equal(await item.failure(), null); await item.saveAs(path)
  const bytes = await readFile(path); assert.equal(bytes.subarray(0, 5).toString(), '%PDF-')
  const sha256 = hash(bytes), corresponding = [...pdfs.values()].find(value => value.sha256 === sha256 && value.mode === 'false')
  assert(corresponding, 'Download bytes must match an authenticated preview response')
  report.downloads.push({ path: `.cache/resume-p6/browser/${name}.pdf`, bytes: bytes.length, sha256, matchesPreview: true })
  return sha256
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
    if (request.method() === 'POST' && /\/resumes\/[^/]+\/(generations|candidates|scores|photo|exports\/candidates)(\/|$)/.test(path)) report.aiMutationRequests.push(path)
  })
  page.on('response', response => {
    const task = (async () => {
      const url = new URL(response.url())
      if (response.status() >= 400) report.failedResources.push({ path: url.pathname, status: response.status() })
      if (response.status() !== 200 || !url.pathname.includes('/api/resume/v1/resumes/')) return
      if (/\/exports\/[^/]+\/file$/.test(url.pathname)) {
        const bytes = await response.body(), exportId = url.pathname.split('/').at(-2), mode = url.searchParams.get('download') || 'false'
        assert.equal(bytes.subarray(0, 5).toString(), '%PDF-')
        assert((response.headers()['cache-control'] || '').includes('no-store'))
        pdfs.set(`${exportId}:${mode}`, { exportId, mode, sha256: hash(bytes), size: bytes.length })
      } else if (/\/exports(?:\/[^/]+)?$/.test(url.pathname)) {
        const envelope = await response.json(), values = Array.isArray(envelope.data) ? envelope.data : [envelope.data]
        for (const value of values) if (value?.exportId) exports.set(value.exportId, { ...value })
      }
    })().catch(error => report.pageErrors.push(`response-audit: ${scrub(error.message)}`))
    responses.push(task)
  })
  stage = 'ui-registration-login'
  await page.goto(new URL('/resumes', base).href)
  await page.waitForURL(url => url.pathname === '/account')
  await page.getByRole('button', { name: '注册', exact: true }).click()
  await page.getByLabel('用户名', { exact: true }).fill(username)
  await page.getByLabel('密码', { exact: true }).fill(password)
  await page.getByLabel('确认密码', { exact: true }).fill(password)
  await page.getByRole('button', { name: '注册并登录', exact: true }).click()
  await page.waitForURL(url => url.pathname === '/resumes')
  await page.getByRole('button', { name: '退出', exact: true }).click()
  await page.waitForURL(url => url.pathname === '/account')
  await page.getByLabel('用户名', { exact: true }).fill(username)
  await page.getByLabel('密码', { exact: true }).fill(password)
  await page.locator('.account-card form').getByRole('button', { name: '登录', exact: true }).click()
  await page.waitForURL(url => url.pathname === '/resumes')
  pass(stage)

  stage = 'create-empty-resume'
  await page.getByLabel('新简历名称', { exact: true }).fill('P6 浏览器验收简历')
  await mutation(() => page.getByRole('button', { name: '新建空简历', exact: true }).click(), '/api/resume/v1/resumes', 201)
  await page.waitForURL(url => url.pathname === '/resumes/editor' && url.searchParams.has('id'))
  const id = new URL(page.url()).searchParams.get('id')
  await visible(page.getByLabel('姓名', { exact: true }))
  assert.equal(await page.getByLabel('姓名', { exact: true }).inputValue(), '')
  assert.equal(await page.getByLabel('描述 1-1-1', { exact: true }).inputValue(), '')
  pass(stage, { fabricatedDefaultBiography: false })

  stage = 'first-generation-fails-closed'
  await visible(page.getByText('定向生成暂不可用', { exact: true }))
  assert.equal(await page.getByRole('button', { name: '按岗位生成中文简历', exact: true }).isDisabled(), true)
  pass(stage, { noInventedGeneratedContent: true })

  stage = 'structured-input-and-reordering'
  await page.getByLabel('姓名', { exact: true }).fill('林知远')
  await page.getByLabel('求职方向 / 个人定位', { exact: true }).fill('软件工程 · 后端开发实习方向')
  await page.getByRole('button', { name: '添加联系方式', exact: true }).click()
  await page.getByLabel('联系方式名称 1', { exact: true }).fill('邮箱')
  await page.getByLabel('联系方式内容 1', { exact: true }).fill('fictional@example.invalid')
  await page.getByLabel('联系方式链接 1', { exact: true }).fill('mailto:fictional@example.invalid')
  await page.getByLabel('模块标题 1', { exact: true }).fill('教育背景')
  await page.getByLabel('条目名称 1-1', { exact: true }).fill('示例大学')
  await page.getByLabel('条目说明 1-1', { exact: true }).fill('软件工程本科（虚构验收数据）')
  await page.getByLabel('条目时间 1-1', { exact: true }).fill('2023.09 - 2027.06')
  await page.getByLabel('描述 1-1-1', { exact: true }).fill('完成软件工程课程实践，使用结构化内容记录项目设计与验收过程。')
  await page.getByRole('button', { name: '添加条目到模块 1', exact: true }).click()
  await page.getByLabel('条目名称 1-2', { exact: true }).fill('课程实践')
  await page.getByLabel('描述 1-2-1', { exact: true }).fill('练习接口设计、版本管理与软件测试。')
  await page.getByRole('button', { name: '上移条目 1-2', exact: true }).click()
  assert.equal(await page.getByLabel('条目名称 1-1', { exact: true }).inputValue(), '课程实践')
  await page.getByRole('button', { name: '下移条目 1-1', exact: true }).click()
  await page.getByRole('button', { name: '删除条目 1-2', exact: true }).click()
  await page.getByRole('button', { name: '＋ 添加内容模块', exact: true }).click()
  await page.getByLabel('模块标题 2', { exact: true }).fill('项目经历')
  await page.getByLabel('条目名称 2-1', { exact: true }).fill('简历编辑与导出实践')
  await page.getByLabel('描述 2-1-1', { exact: true }).fill('完成表单编辑、保存与单页 PDF 导出流程。此处仅为虚构验收示例。')
  await page.getByRole('button', { name: '添加描述 2-1', exact: true }).click()
  await page.getByLabel('描述 2-1-2', { exact: true }).fill('临时描述，用于验证删除。')
  await page.getByRole('button', { name: '删除描述 2-1-2', exact: true }).click()
  await page.getByRole('button', { name: '上移模块 2', exact: true }).click()
  assert.equal(await page.getByLabel('模块标题 1', { exact: true }).inputValue(), '项目经历')
  await page.getByRole('button', { name: '下移模块 1', exact: true }).click()
  await page.getByLabel('正文字号', { exact: true }).fill('11')
  await page.getByLabel('页边距', { exact: true }).fill('18')
  pass(stage)

  stage = 'save-and-exact-revision-preview'
  const first = await mutation(() => page.getByRole('button', { name: '保存', exact: true }).click(), '/save')
  assert.deepEqual(Object.keys(first.request).sort(), ['document', 'expectedRevision', 'expectedVersionId', 'operationId'])
  await saved()
  const stored = await body(id)
  assert.equal(stored.content.revision, first.data.revision)
  assert.deepEqual(stored.content.document.sections.map(section => section.title), ['教育背景', '项目经历'])
  assert.equal(stored.content.document.layout.fontSizePt, 11)
  await page.getByRole('button', { name: '保存并更新预览', exact: true }).click()
  await previewReady()
  assert.equal((await body(id)).content.revision, first.data.revision)
  pass(stage, { revision: first.data.revision, noChangeSaveReusesRevision: true })
  await shot('01-editor-preview')
  const firstHash = await download('01-first-download'); pass('download-matches-preview', { sha256: firstHash })

  stage = 'p5-provider-unavailable-boundaries'
  const aiPanel = page.getByRole('region', { name: 'AI 候选与评分', exact: true })
  const photoPanel = page.getByRole('region', { name: '简历照片', exact: true })
  await visible(aiPanel); await visible(photoPanel)
  const aiResponse = await context.request.get(new URL('/api/resume/v1/ai-capabilities', base).href)
  assert.equal(aiResponse.status(), 200); const aiCapabilities = (await aiResponse.json()).data
  assert.equal(aiCapabilities.candidatesReady, false); assert.equal(aiCapabilities.scoresReady, false)
  assert.equal(aiCapabilities.notificationsReady, false); assert.equal(aiCapabilities.legacyComponentsReady, false)
  const photoResponse = await context.request.get(new URL(`/api/resume/v1/resumes/${encodeURIComponent(id)}/photo-options`, base).href)
  assert.equal(photoResponse.status(), 200); const photoOptions = (await photoResponse.json()).data
  assert.equal(photoOptions.ready, false); assert.deepEqual(photoOptions.items, [])
  await visible(aiPanel.getByText('AI 服务尚未提供适配当前简历的接口。候选与评分暂不可用，仍可手动编辑、保存和导出。', { exact: true }))
  await visible(photoPanel.getByText('照片服务尚未提供可用于简历的可信资产，暂不能添加照片。已有内容可继续编辑和导出。', { exact: true }))
  assert.equal(await aiPanel.getByRole('button', { name: '生成或重试本次候选', exact: true }).isDisabled(), true)
  assert.equal(await aiPanel.getByRole('button', { name: '评分或重试本次请求', exact: true }).isDisabled(), true)
  assert.equal(await photoPanel.getByRole('button', { name: '应用照片并保存', exact: true }).count(), 0)
  await visible(aiPanel.getByText('正文包含手工新增或改写的内容，尚未通过事实库确认。质量评分不会将其标记为已确认事实；生成候选前需先核实。', { exact: true }))
  await page.getByLabel('简历优化需求', { exact: true }).fill('仅精简已有职责（虚构 P6 验收输入）')
  await aiPanel.getByRole('button', { name: '检查 AI 服务', exact: true }).click()
  await visible(aiPanel.getByRole('button', { name: '检查 AI 服务', exact: true }))
  assert.equal(await page.getByLabel('简历优化需求', { exact: true }).inputValue(), '仅精简已有职责（虚构 P6 验收输入）')
  await aiPanel.screenshot({ path: join(output, '08-ai-unavailable.png') })
  await photoPanel.screenshot({ path: join(output, '09-photo-unavailable.png') })
  report.screenshots.push({ name: '08-ai-unavailable', path: '.cache/resume-p6/browser/08-ai-unavailable.png' }, { name: '09-photo-unavailable', path: '.cache/resume-p6/browser/09-photo-unavailable.png' })
  report.aiCapabilities = aiCapabilities; report.photoOptions = photoOptions
  pass(stage, { aiWritesDisabled: true, inputPreserved: true, manualFactsUnverified: true, noAutomaticPhotoSelection: true })

  stage = 'reload-persistence'
  await page.reload(); await visible(page.getByLabel('姓名', { exact: true })); await previewReady()
  assert.equal(await page.getByLabel('姓名', { exact: true }).inputValue(), '林知远')
  assert.equal(await page.getByLabel('模块标题 2', { exact: true }).inputValue(), '项目经历')
  pass(stage)

  stage = 'recovery-after-real-save-response-loss'
  let droppedRequest, droppedReceipt, commitReceived, commitFailed
  const committedSignal = new Promise((resolve, reject) => { commitReceived = resolve; commitFailed = reject })
  const droppedPattern = `**/api/resume/v1/resumes/${id}/save`
  const dropRealSaveResponse = async route => {
    try {
      droppedRequest = route.request().postDataJSON()
      const response = await route.fetch()
      assert.equal(response.status(), 200)
      const envelope = await response.json(); assert.equal(envelope.code, 'OK')
      droppedReceipt = envelope.data; commitReceived()
      // The real database commit has succeeded. Only delivery to this browser is interrupted.
      await route.abort('failed')
    } catch (error) { commitFailed(error); await route.abort().catch(() => {}) }
  }
  await page.route(droppedPattern, dropRealSaveResponse, { times: 1 })
  await page.getByLabel('求职方向 / 个人定位', { exact: true }).fill('软件工程 · 已提交但响应丢失')
  let commitDeadline
  try {
    await page.getByRole('button', { name: '保存', exact: true }).click()
    await Promise.race([committedSignal, new Promise((_, reject) => { commitDeadline = setTimeout(() => reject(new Error('Real save commit did not complete')), 30000) })])
    await visible(page.getByRole('alert').filter({ hasText: '再次保存会先核实上次提交，当前输入不会被替换。' }))
  } finally { clearTimeout(commitDeadline); await page.unroute(droppedPattern, dropRealSaveResponse) }
  assert.equal((await body(id)).content.revision, droppedReceipt.revision)
  assert.equal((await body(id)).content.document.header.headline, '软件工程 · 已提交但响应丢失')
  await page.getByLabel('求职方向 / 个人定位', { exact: true }).fill('软件工程 · 断线后继续输入')
  const recovered = await mutation(() => page.getByRole('button', { name: '保存', exact: true }).click(), '/save')
  assert.deepEqual(recovered.request, droppedRequest); assert.equal(recovered.data.revision, droppedReceipt.revision)
  await visible(page.getByText('已核实上次保存；之后继续输入的修改尚未保存，请再次保存。', { exact: true }))
  assert.equal(await page.getByLabel('求职方向 / 个人定位', { exact: true }).inputValue(), '软件工程 · 断线后继续输入')
  assert.equal((await body(id)).content.document.header.headline, '软件工程 · 已提交但响应丢失')
  const subsequent = await mutation(() => page.getByRole('button', { name: '保存并更新预览', exact: true }).click(), '/save')
  assert.equal(subsequent.request.expectedRevision, droppedReceipt.revision)
  assert.notEqual(subsequent.request.operationId, droppedRequest.operationId)
  await saved(); await previewReady()
  assert.equal((await body(id)).content.document.header.headline, '软件工程 · 断线后继续输入')
  report.transportFaults.push({ type: 'real-save-response-dropped-after-commit', serverCommitVerified: true, originalOperationReused: true, laterInputPreservedAndSaved: true })
  await shot('10-recovered-save-response')
  pass(stage, { originalOperationReused: true, originalRevisionReused: true, laterInputPreservedAndSaved: true })

  stage = 'continued-editing-during-real-save-response-delay'
  let releaseSave, receiveSave, rejectSave
  const responseGate = new Promise(resolve => { releaseSave = resolve })
  const serverProcessed = new Promise((resolve, reject) => { receiveSave = resolve; rejectSave = reject })
  const savePattern = `**/api/resume/v1/resumes/${id}/save`
  const holdRealSave = async route => {
    try {
      // This reaches the real service. Only delivery of its unchanged response is paused.
      const response = await route.fetch()
      assert.equal(response.status(), 200)
      receiveSave()
      await responseGate
      await route.fulfill({ response })
    } catch (error) { rejectSave(error); await route.abort().catch(() => {}) }
  }
  await page.route(savePattern, holdRealSave, { times: 1 })
  await page.getByLabel('求职方向 / 个人定位', { exact: true }).fill('软件工程 · 保存时提交的快照')
  const delayedSave = mutation(() => page.getByRole('button', { name: '保存', exact: true }).click(), '/save')
  let responseDeadline
  try {
    await Promise.race([serverProcessed, delayedSave, new Promise((_, reject) => { responseDeadline = setTimeout(() => reject(new Error('Real save response did not arrive')), 30000) })])
    await page.getByLabel('求职方向 / 个人定位', { exact: true }).fill('软件工程 · 保存期间继续编辑的内容')
  } finally { clearTimeout(responseDeadline); releaseSave(); await page.unroute(savePattern, holdRealSave) }
  await delayedSave
  await visible(page.getByText('已保存提交时的内容；保存期间继续输入的修改尚未保存。', { exact: true }))
  assert.equal(await page.getByLabel('求职方向 / 个人定位', { exact: true }).inputValue(), '软件工程 · 保存期间继续编辑的内容')
  assert.equal((await body(id)).content.document.header.headline, '软件工程 · 保存时提交的快照')
  report.delayedRealResponses = 1
  report.transportFaults.push({ type: 'real-save-response-delayed', responseUnmodified: true })
  pass(stage, { responseUnmodified: true, laterInputRetained: true })

  stage = 'unsaved-and-old-preview-marking'
  const oldSrc = await page.locator('iframe').getAttribute('src')
  await page.getByLabel('求职方向 / 个人定位', { exact: true }).fill('软件工程 · Java 后端开发实习方向')
  await visible(page.getByText('有未保存修改：下方 PDF 仍对应已保存内容。', { exact: true }))
  const second = await mutation(() => page.getByRole('button', { name: '保存', exact: true }).click(), '/save')
  await saved(); assert.notEqual(second.data.revision, first.data.revision)
  await visible(page.getByText('当前显示旧预览，与所选修订或当前排版资源不一致。', { exact: true }))
  assert.equal(await page.locator('iframe').getAttribute('src'), oldSrc)
  await shot('02-stale-preview'); pass(stage)
  await page.getByRole('button', { name: '保存并更新预览', exact: true }).click(); await previewReady()

  stage = 'history-restore-and-explicit-history-preview'
  await page.getByRole('link', { name: '历史版本', exact: true }).click()
  await visible(page.getByRole('heading', { name: '当前已保存内容', exact: true }))
  await page.getByRole('button', { name: '恢复为新版本', exact: true }).click()
  await mutation(() => page.getByRole('button', { name: '确认恢复', exact: true }).click(), '/restore')
  await visible(page.getByText('已复制所选历史内容为新当前版本，原历史仍保留。', { exact: true }))
  assert.equal(await page.locator('.resume-version-button').count(), 2)
  await page.locator('.resume-version-button').last().click()
  await visible(page.getByRole('heading', { name: '所选历史内容', exact: true }))
  await visible(page.getByText('正在查看选中的历史修订，不会改变当前版本。', { exact: true }))
  await previewReady(); await shot('03-history-preview', true); pass(stage)
  await page.getByRole('link', { name: '继续编辑', exact: true }).click()
  await visible(page.getByLabel('姓名', { exact: true }))
  await page.getByRole('button', { name: '保存并更新预览', exact: true }).click(); await previewReady()

  stage = 'overflow-keeps-saved-content-and-previous-pdf'
  const beforeOverflow = await page.locator('iframe').getAttribute('src')
  const longText = '这是用于验证单页溢出提示的虚构描述，完整内容应保存并提示精简，不能丢失原文。'.repeat(24)
  await page.getByLabel('描述 2-1-1', { exact: true }).fill(longText)
  for (const number of [2, 3]) {
    await page.getByRole('button', { name: '添加描述 2-1', exact: true }).click()
    await page.getByLabel(`描述 2-1-${number}`, { exact: true }).fill(longText)
  }
  const overflow = await mutation(() => page.getByRole('button', { name: '保存并更新预览', exact: true }).click(), '/save')
  await saved()
  await visible(page.getByText('内容超出 A4 单页。请精简描述、减少重复条目，或在允许范围内调整排版后重新保存。', { exact: true }), 180000)
  assert.equal(await page.getByLabel('描述 2-1-1', { exact: true }).inputValue(), longText)
  assert.equal((await body(id)).content.document.sections[1].entries[0].bullets[2].text, longText)
  assert.equal(await page.locator('iframe').getAttribute('src'), beforeOverflow)
  await visible(page.getByText('当前显示旧预览，与所选修订或当前排版资源不一致。', { exact: true }))
  await shot('04-overflow-preserved'); pass(stage, { revision: overflow.data.revision })

  stage = 'shorten-and-regenerate-after-overflow'
  for (const number of [3, 2]) await page.getByRole('button', { name: `删除描述 2-1-${number}`, exact: true }).click()
  await page.getByLabel('描述 2-1-1', { exact: true }).fill('精简虚构验收内容，保留结构化编辑、修订保存和单页 PDF 导出的要点。')
  await mutation(() => page.getByRole('button', { name: '保存并更新预览', exact: true }).click(), '/save')
  await previewReady(); await saved()
  await visible(page.getByRole('region', { name: '简历照片', exact: true }).getByText('照片服务尚未提供可用于简历的可信资产，暂不能添加照片。已有内容可继续编辑和导出。', { exact: true }))
  await shot('05-recovered-preview')
  const recoveredHash = await download('02-recovered-download')
  assert.notEqual(firstHash, recoveredHash); pass(stage, { sha256: recoveredHash })

  stage = 'unsaved-navigation-confirmation'
  await page.getByLabel('姓名', { exact: true }).fill('尚未保存的姓名')
  await page.getByRole('link', { name: '返回列表', exact: true }).click()
  await visible(page.getByRole('dialog', { name: '未保存修改', exact: true }))
  await shot('06-unsaved-navigation')
  await page.getByRole('button', { name: '继续编辑', exact: true }).click()
  assert.equal(new URL(page.url()).pathname, '/resumes/editor')
  assert.equal(await page.getByLabel('姓名', { exact: true }).inputValue(), '尚未保存的姓名')
  await page.getByRole('link', { name: '返回列表', exact: true }).click()
  await page.getByRole('button', { name: '放弃修改并继续', exact: true }).click()
  await page.waitForURL(url => url.pathname === '/resumes')
  assert.equal((await body(id)).content.document.header.name, '林知远'); pass(stage)

  stage = 'list-copy-rename-delete'
  const originalCard = page.locator('.resume-list article').filter({ has: page.getByRole('heading', { name: 'P6 浏览器验收简历', exact: true }) })
  await originalCard.getByRole('button', { name: '复制', exact: true }).click()
  await page.getByLabel('副本名称', { exact: true }).fill('P6 独立副本')
  const copied = await mutation(() => originalCard.getByRole('button', { name: '确认', exact: true }).click(), '/copy')
  const copyCard = page.locator('.resume-list article').filter({ has: page.getByRole('heading', { name: 'P6 独立副本', exact: true }) })
  await visible(copyCard); assert.notEqual(copied.data.resumeId, id)
  assert.deepEqual((await body(copied.data.resumeId)).content.document, (await body(id)).content.document)
  await copyCard.getByRole('button', { name: '重命名', exact: true }).click()
  await page.getByLabel('新的名称', { exact: true }).fill('P6 副本已重命名')
  await mutation(() => copyCard.getByRole('button', { name: '确认', exact: true }).click(), '/rename')
  const renamedCard = page.locator('.resume-list article').filter({ has: page.getByRole('heading', { name: 'P6 副本已重命名', exact: true }) })
  await visible(renamedCard); await shot('07-list-copy-renamed')
  assert.equal((await body(id)).resume.title, 'P6 浏览器验收简历')
  await renamedCard.getByRole('button', { name: '删除', exact: true }).click()
  await mutation(() => renamedCard.getByRole('button', { name: '确认删除整份简历', exact: true }).click(), '/delete')
  await until(() => page.locator('.resume-list article').count(), value => value === 1, 'copy deletion')
  await originalCard.getByRole('button', { name: '删除', exact: true }).click()
  await mutation(() => originalCard.getByRole('button', { name: '确认删除整份简历', exact: true }).click(), '/delete')
  await visible(page.getByRole('heading', { name: '从一份空简历开始', exact: true }))
  pass(stage, { copiedDocumentIndependent: true, testResumesDeleted: true })

  await Promise.all(responses)
  assert.equal(report.pageErrors.length, 0, 'No unhandled browser errors')
  assert.equal(report.aiMutationRequests.length, 0); assert.equal(report.legacyAiRequests.length, 0)
  report.exports = [...exports.values()].map(value => ({ exportId: value.exportId, revision: value.revision, status: value.status, errorCode: value.errorCode, scope: value.scope, pdfSha256: value.pdfSha256 }))
  assert(report.exports.some(value => value.status === 'FAILED' && value.errorCode === 'OVERFLOW'))
  assert(report.exports.some(value => value.status === 'SUCCEEDED' && value.scope === 'SAVED'))
  report.passed = true
} catch (error) {
  report.failure = { stage, message: scrub(error.stack || error.message).slice(0, 6000) }
  if (page) await shot('failure').catch(() => {})
  process.stderr.write(`FAIL ${stage}: ${scrub(error.message)}\n`)
  process.exitCode = 1
} finally {
  await browser?.close()
  report.completedAt = new Date().toISOString()
  await writeFile(join(output, 'verification.json'), JSON.stringify(report, null, 2) + '\n', { mode: 0o600 })
  process.stdout.write(`Browser result: ${report.passed ? 'PASS' : 'FAIL'}; ${report.checks.length} completed checks; .cache/resume-p6/browser/verification.json\n`)
}
