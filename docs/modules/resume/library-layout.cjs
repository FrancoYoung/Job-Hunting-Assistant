// 可选浏览器验收，使用本机 Chrome 和外置 playwright。仓库根目录执行
// npm --prefix frontend run build
// NODE_PATH=/path/to/node_modules node docs/modules/resume/library-layout.cjs [构建目录]
// 只读本地静态文件，使用虚构账号和简历，所有网络请求均由脚本拦截。
const { describe, test, before, after, beforeEach } = require('node:test')
const assert = require('node:assert/strict')
const path = require('node:path')
const { chromium } = require('playwright')

const dist = path.resolve(process.argv[2] || path.join(__dirname, '../../../frontend/dist'))
const origin = 'http://127.0.0.1:4173'
const rows = ['前端开发实习 · 项目经历版', '软件测试实习 · 接口测试版', '校招 · 通用简历'].map((name, i) => ({
  name, id: 'r' + i, currentVersionId: 'v1', revision: 1,
  storageMode: i === 2 ? 'MEMORY' : 'MYSQL', updatedAt: new Date(Date.UTC(2026, 11, 15 - i)).toISOString(),
}))
const contact = { name: '测试用户', phone: '', city: '', email: '' }
const responses = {
  '/api/account/me': { kind: 'USER', guestAvailable: false, user: { username: contact.name, role: 'STUDENT', userId: 'test' } },
  '/api/account/avatar': { image: null },
  '/api/account/csrf': { token: 'test', headerName: 'X-CSRF-TOKEN' },
  '/api/resume': rows,
  '/api/resume/facts': { profileId: 'test', revision: 'p1', basics: { ...contact, confirmed: true }, experiences: [] },
  '/api/jobs/target-snapshots': [],
  '/api/jobs/recruitments': { items: [], total: 0, page: 0, size: 20 },
}
for (const row of rows) {
  responses['/api/resume/' + row.id] = { ...row, versions: [{
    id: 'v1', label: '初稿', createdAt: row.updatedAt, contact, taskId: null,
    design: { templateId: 'minimal', templateVersion: 1, color: '#24594b', fontSize: 11, lineHeight: 1.6, margin: 18 },
    snapshot: { resumeId: row.id, versionId: 'v1', revision: 'c1', language: 'zh-CN',
      profileRevision: 'p1', targetId: '', targetRevision: '', sections: [] },
  }] }
}

let browser
before(async () => { browser = await chromium.launch({ channel: 'chrome', headless: true }) })
after(async () => { await browser?.close() })

async function openLibrary(page) {
  await page.goto(origin + '/resumes')
  await page.getByText('共 3 份', { exact: true }).waitFor()
  await page.evaluate(() => document.fonts.ready)
  assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), '页面横向溢出')
}

// 只允许纵向滚动。自动滚入视图可能横向移动 overflow:hidden 容器，掩盖操作列被裁切的问题。
async function checkVisible(locator, firstScreen = false) {
  const visible = await locator.evaluate(async (el, firstScreen) => {
    if (!firstScreen) window.scrollBy({ top: el.getBoundingClientRect().top - innerHeight / 2, behavior: 'instant' })
    const rect = el.getBoundingClientRect()
    const hit = document.elementFromPoint(rect.x + rect.width / 2, rect.y + rect.height / 2)
    const ratio = await new Promise(resolve => {
      const observer = new IntersectionObserver(([entry]) => {
        observer.disconnect()
        resolve(entry.intersectionRatio)
      })
      observer.observe(el)
    })
    return rect.width > 0 && rect.height > 0 && ratio >= 0.99 && el.contains(hit)
  }, firstScreen)
  assert.ok(visible, '未完整显示或中心点被遮挡：' + locator)
}

for (const [width, height] of [[360, 800], [390, 844], [430, 932], [1092, 764]]) {
  describe('简历库 ' + width + ' × ' + height, () => {
    let page
    beforeEach(async t => {
      page = await browser.newPage({ viewport: { width, height }, reducedMotion: 'reduce', serviceWorkers: 'block' })
      page.setDefaultTimeout(5000)
      const errors = []
      page.on('pageerror', e => errors.push(e.message))
      await page.route('**/*', route => {
        const req = route.request(), url = new URL(req.url()), key = url.pathname
        if (url.origin === origin && req.method() === 'GET') {
          if (key === '/resumes' || key === '/resumes/editor') return route.fulfill({ path: path.join(dist, 'index.html') })
          if (/^\/assets\/[\w.-]+$/.test(key)) return route.fulfill({ path: path.join(dist, key) })
          if (Object.hasOwn(responses, key)) return route.fulfill({ json: { code: 'OK', message: '', data: responses[key] } })
        }
        errors.push(req.method() + ' ' + url.href)
        return route.abort()
      })
      t.after(async () => {
        await page.close()
        assert.deepEqual(errors, [])
      })
    })

    test('首屏标题横排且可以新建', async () => {
      await openLibrary(page)
      const title = page.getByRole('heading', { name: '我的简历', level: 1 })
      const lines = await title.evaluate(el => {
        const text = document.createRange()
        text.selectNodeContents(el)
        return new Set([...text.getClientRects()].map(rect => rect.top)).size
      })
      assert.equal(lines, 1, '简历标题应在一行内显示')
      await checkVisible(title, true)
      const create = page.getByRole('button', { name: '新建简历' })
      await checkVisible(create, true)
      await create.click()
      await page.getByRole('heading', { name: '新建简历', level: 1 }).waitFor()
    })

    test('逐份核对保存位置、更多操作和编辑目标', async () => {
      for (const row of rows) {
        await openLibrary(page)
        const item = page.getByRole('listitem').filter({ hasText: row.name })
        const edit = item.getByRole('link', { name: '编辑简历' })
        await checkVisible(edit)
        await checkVisible(item.getByText(row.storageMode === 'MYSQL' ? '已同步至云端账号' : '临时保存'))
        const more = item.getByRole('button', { name: /更多操作/ })
        await checkVisible(more)
        await more.click()
        await checkVisible(item.getByRole('button', { name: '复制简历' }))
        await more.click()
        await checkVisible(edit)
        await edit.click()
        await page.waitForURL(origin + '/resumes/editor?id=' + row.id)
        assert.equal(await page.getByLabel('简历名称', { exact: true }).inputValue(), row.name)
      }
    })

    // 直达编辑页，避免简历库的入口故障遮蔽工具栏自身的回归。
    test('补充检查：编辑页简历名、保存提示和 PDF 工具栏', async () => {
      await page.goto(origin + '/resumes/editor?id=' + rows[0].id)
      const toolbar = page.getByRole('region', { name: '简历操作栏' })
      await toolbar.waitFor()
      await page.evaluate(() => document.fonts.ready)
      await checkVisible(toolbar.getByText(rows[0].name, { exact: true }), true)
      await checkVisible(toolbar.getByText('已保存到账号', { exact: true }), true)
      for (const name of ['立即保存', '预览 PDF', '下载 PDF']) {
        const action = toolbar.getByRole('button', { name, exact: true })
        await checkVisible(action, true)
        await action.click({ trial: true }) // 验证能接收点击，不发出保存或导出请求。
      }
    })
  })
}
