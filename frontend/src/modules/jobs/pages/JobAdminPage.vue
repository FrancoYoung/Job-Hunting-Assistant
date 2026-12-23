<script setup lang="ts">
import { computed, nextTick, onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import * as api from '../api/business'
import PostingEditor from '../components/PostingEditor.vue'
import CampusCollectionPanel from '../components/CampusCollectionPanel.vue'
import { useJobsAvailability } from '../model/useJobsAvailability'
const { capabilities, checking, availabilityError, refreshAvailability } = useJobsAvailability()
const statusLabels: Record<string, string> = { DRAFT: '草稿', PUBLISHED: '已发布', ACTIVE: '招聘中', EXPIRED: '已过期', RECHECK: '待重新核验', ARCHIVED: '已归档', SUCCEEDED: '采集成功', FAILED: '采集失败', PARTIAL: '部分成功', RUNNING: '采集中' }
const kind = ref<api.Kind>('profiles'), entries = ref<api.Resource<api.Posting>[]>([]), categories = ref<api.Resource<api.Category>[]>([]), directions = ref<api.Resource<api.Posting>[]>([])
const editing = ref<api.Resource<api.Posting> | undefined>(), form = ref<api.Posting | null>(null), busy = ref(false), error = ref(''), info = ref(''), page = ref(1), total = ref(0)
const categoryName = ref(''), parentId = ref(''), categoryEdit = ref<api.Resource<api.Category> | undefined>(), runs = ref<api.Resource<api.Run>[]>([])
const catalog = ref<HTMLElement>()
const kindLabel = computed(() => kind.value === 'profiles' ? '岗位画像' : '招聘职位')
const categoryLabels = computed(() => new Map(categories.value.map(c => [c.id, c.value.name])))
function statusTone(status: string) {
  if (['PUBLISHED', 'ACTIVE', 'SUCCEEDED'].includes(status)) return 'positive'
  if (['RECHECK', 'PARTIAL'].includes(status)) return 'warning'
  if (['EXPIRED', 'FAILED'].includes(status)) return 'negative'
  return ''
}
async function focusCatalog() {
  await nextTick()
  catalog.value?.focus({ preventScroll: true })
  if (catalog.value && catalog.value.getBoundingClientRect().top < 0) catalog.value.scrollIntoView({ block: 'start' })
}
async function action(work: () => Promise<void>) { busy.value = true; error.value = ''; info.value = ''; try { await work() } catch (e) { error.value = api.messageOf(e) } finally { busy.value = false } }
async function load() {
  const results = await Promise.all([api.listPostings(kind.value, { page: String(page.value), size: '20' }, true), api.categories(), api.listPostings('profiles', { size: '100' })])
  entries.value = results[0].items; total.value = results[0].total; categories.value = results[1]; directions.value = results[2].items
}
async function showPage(number: number, value = kind.value) {
  kind.value = value
  page.value = number
  entries.value = []
  total.value = 0
  await action(load)
  await focusCatalog()
}
function edit(entry?: api.Resource<api.Posting>) {
  editing.value = entry
  form.value = entry ? JSON.parse(JSON.stringify(entry.value)) : api.emptyPosting()
  info.value = ''
  error.value = ''
  void focusCatalog()
}
function closeEditor() { form.value = null; void focusCatalog() }
async function save(value: api.Posting) { await action(async () => { await api.savePosting(kind.value, value, editing.value); form.value = null; await load(); info.value = '岗位已保存' }); await focusCatalog() }
async function archive(entry: api.Resource<api.Posting>) { await action(async () => { await api.archivePosting(kind.value, entry); await load(); info.value = '岗位已归档，历史快照保持不变' }) }
function clearCategory() { categoryName.value = ''; parentId.value = ''; categoryEdit.value = undefined }
async function saveCategory() { await action(async () => { await api.saveCategory({ name: categoryName.value, parentId: parentId.value }, categoryEdit.value); clearCategory(); await load() }) }
function editCategory(c: api.Resource<api.Category>) { categoryEdit.value = c; categoryName.value = c.value.name; parentId.value = c.value.parentId }
async function deleteCategory(c: api.Resource<api.Category>) { await action(async () => { await api.deleteCategory(c); if (categoryEdit.value?.id === c.id) clearCategory(); await load() }) }
async function collect() {
  if (!capabilities.value?.sourceConfigured) return
  await action(async () => {
    const run = await api.collect()
    const summary = '采集状态：' + (statusLabels[run.value.status] || run.value.status) + '；新增 ' + run.value.created + ' 条，跳过 ' + run.value.skipped + ' 条。'
    if (run.value.status === 'FAILED' || run.value.status === 'PARTIAL') error.value = summary + run.value.errorCode
    else info.value = summary + '新职位仍是草稿，请核对后发布。'
    runs.value = await api.collectionRuns(); await load()
  })
}
async function refreshRuns() { await action(async () => { runs.value = await api.collectionRuns() }) }
async function seed() { await action(async () => { const result = await api.seedCatalog(); await load(); info.value = '已添加 ' + result.created + ' 个方向草稿，请核对后发布。' }) }
onMounted(() => action(load))
</script>
<template>
  <section class="admin-page">
    <header class="admin-heading">
      <div><h1>岗位数据管理</h1><p>维护岗位画像，核对并发布招聘职位。</p></div>
      <RouterLink class="admin-btn" to="/jobs">返回找岗位 <span aria-hidden="true">→</span></RouterLink>
    </header>

    <div class="jobs-layout">
      <section ref="catalog" class="admin-panel catalog" tabindex="-1" :aria-label="kindLabel">
        <div v-if="form" class="toolbar">
          <h2>{{ editing ? '编辑' : '新增' }}{{ kindLabel }}</h2>
          <button class="admin-btn small" :disabled="busy" @click="closeEditor">返回列表</button>
        </div>
        <template v-else>
          <div class="toolbar">
            <div class="kind-switch" role="group" aria-label="岗位数据类型">
              <button :aria-pressed="kind === 'profiles'" :disabled="busy" @click="showPage(1, 'profiles')">岗位画像</button>
              <button :aria-pressed="kind === 'recruitments'" :disabled="busy" @click="showPage(1, 'recruitments')">招聘职位</button>
            </div>
            <div class="actions">
              <button v-if="kind === 'profiles'" class="admin-btn" :disabled="busy" @click="seed">添加常见方向草稿</button>
              <button class="admin-btn primary" :disabled="busy" @click="edit()">
                <svg aria-hidden="true" width="16" height="16" viewBox="0 0 16 16"><path d="M8 2v12M2 8h12" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" /></svg>
                新增{{ kind === 'profiles' ? '画像' : '职位' }}
              </button>
            </div>
          </div>
          <p class="hint">草稿和归档记录不会出现在学生列表。</p>
        </template>

        <div v-if="error" class="admin-message error" role="alert">{{ error }}</div>
        <p v-else-if="info" class="admin-message success" role="status">{{ info }}</p>
        <p v-else-if="busy && !form" class="admin-message" role="status">正在处理…</p>
        <PostingEditor v-if="form" :value="form" :mode="kind" :categories="categories" :directions="directions" :busy="busy" @save="save" @cancel="closeEditor" />
        <template v-else>
          <table v-if="entries.length" class="admin-table" :aria-label="kindLabel + '列表'">
            <thead>
              <tr><th scope="col">{{ kind === 'profiles' ? '方向与分类' : '职位与公司' }}</th><th scope="col">状态</th><th scope="col">修订</th><th scope="col">操作</th></tr>
            </thead>
            <tbody>
              <tr v-for="entry in entries" :key="entry.id">
                <th scope="row">
                  {{ entry.value.title }}
                  <span class="secondary">{{ kind === 'profiles' ? categoryLabels.get(entry.value.categoryId) || '未分类' : entry.value.company }}</span>
                </th>
                <td><span class="admin-status" :class="statusTone(entry.value.status)">{{ statusLabels[entry.value.status] || entry.value.status }}</span></td>
                <td class="revision">{{ entry.revision }}</td>
                <td>
                  <div class="actions">
                    <button class="admin-btn small" :disabled="busy" @click="edit(entry)">编辑</button>
                    <button class="admin-btn small" :disabled="busy || entry.value.status === 'ARCHIVED'" @click="archive(entry)">归档</button>
                  </div>
                </td>
              </tr>
            </tbody>
          </table>
          <div v-else-if="!busy && !error" class="admin-empty empty-catalog">
            <svg width="112" height="92" viewBox="0 0 112 92" fill="none" aria-hidden="true">
              <ellipse cx="56" cy="81" rx="40" ry="4" fill="#b1cefa" opacity=".42" />
              <circle cx="55" cy="44" r="39" fill="#e1edff" />
              <g stroke-linecap="round" stroke-linejoin="round" stroke-width="2">
                <path d="M44 30v-7a4 4 0 0 1 4-4h16a4 4 0 0 1 4 4v7" stroke="#5e90da" stroke-width="4"/>
                <rect x="22" y="29" width="68" height="45" rx="7" fill="#c1dafa" stroke="#89afeb" />
                <path d="M22 43v-8q0-7 7-7h54q7 0 7 7v8q-34 17-68 0Z" fill="#fff" stroke="#5e90da"/>
                <rect x="51" y="46" width="10" height="10" rx="2" fill="#d9eaff" stroke="#5e90da" />
                <circle cx="82" cy="66" r="14" fill="#487ed4" stroke="#fff"/>
                <path d="M76 66h12m-6-6v12" stroke="#fff"/>
                <path d="M12 27h7m-3.5-3.5v7M87 16h8m-4-4v8" stroke="#91b5ec"/>
              </g>
            </svg>
            <h2>暂无{{ kindLabel }}</h2>
            <p>{{ kind === 'profiles' ? '先添加岗位分类，或从常见方向草稿开始。' : '可手工新增招聘职位，或从企业官网采集。' }}</p>
          </div>
          <div v-else-if="error && !busy" class="admin-empty"><button class="admin-btn" @click="action(load)">重新加载列表</button></div>
          <nav v-if="entries.length || page > 1" class="admin-pagination" :aria-label="kindLabel + '分页'">
            <span>共 {{ total }} 条<span v-if="total > 20"> · 第 {{ page }} / {{ Math.ceil(total / 20) }} 页</span></span>
            <div v-if="page > 1 || total > 20" class="actions">
              <button class="admin-btn small" :disabled="busy || page <= 1" @click="showPage(page - 1)">上一页</button>
              <button class="admin-btn small" :disabled="busy || page * 20 >= total" @click="showPage(page + 1)">下一页</button>
            </div>
          </nav>
        </template>
      </section>

      <aside class="admin-panel tools" aria-label="岗位分类和采集工具">
        <details class="tool">
          <summary>
            <svg aria-hidden="true" viewBox="0 0 24 24"><rect x="3" y="3" width="7" height="7" rx="1.5"/><rect x="14" y="3" width="7" height="7" rx="1.5"/><rect x="3" y="14" width="7" height="7" rx="1.5"/><rect x="14" y="14" width="7" height="7" rx="1.5"/></svg>
            <span>岗位分类管理<small>共 {{ categories.length }} 个分类</small></span>
          </summary>
          <form class="category-form" @submit.prevent="saveCategory">
            <label>分类名称<input v-model="categoryName" class="admin-input" required maxlength="80" :disabled="busy"></label>
            <label>上级分类
              <select v-model="parentId" class="admin-input" :disabled="busy">
                <option value="">根分类</option>
                <option v-for="c in categories.filter(c => !c.value.parentId && c.id !== categoryEdit?.id)" :key="c.id" :value="c.id">{{ c.value.name }}</option>
              </select>
            </label>
            <div class="actions">
              <button class="admin-btn primary small" :disabled="busy">{{ categoryEdit ? '保存修改' : '新增分类' }}</button>
              <button v-if="categoryEdit" type="button" class="admin-btn small" :disabled="busy" @click="clearCategory">取消</button>
            </div>
          </form>
          <ul v-if="categories.length" class="category-list">
            <li v-for="c in categories" :key="c.id">
              <span><small v-if="c.value.parentId" class="secondary">{{ categoryLabels.get(c.value.parentId) }}</small>{{ c.value.name }}</span>
              <div class="actions">
                <button class="admin-btn small" :disabled="busy" @click="editCategory(c)">编辑</button>
                <button class="admin-btn small danger" :disabled="busy" @click="deleteCategory(c)">删除</button>
              </div>
            </li>
          </ul>
        </details>

        <CampusCollectionPanel @updated="action(load)" />

        <details class="tool">
          <summary>
            <svg aria-hidden="true" viewBox="0 0 24 24"><path d="m8 7-5 5 5 5m8-10 5 5-5 5M14 4l-4 16" /></svg>
            <span>自定义 JSON 来源采集<small>{{ checking ? '正在检查配置…' : !capabilities ? '配置检查失败' : capabilities.sourceConfigured ? '已配置' : '未配置' }}</small></span>
          </summary>
          <p v-if="!capabilities && availabilityError" class="admin-message error" role="alert">{{ availabilityError }}</p>
          <p v-else-if="!checking" class="hint">{{ capabilities?.sourceConfigured ? '采集后请核对草稿，再发布到职位列表。' : '自定义采集来源尚未配置。仍可使用官方采集或手工新增招聘职位。' }}</p>
          <div class="actions">
            <button :disabled="busy || checking || !capabilities?.sourceConfigured" class="admin-btn small primary" @click="collect">执行一次采集</button>
            <button class="admin-btn small" :disabled="busy || checking" @click="refreshAvailability">刷新功能状态</button>
            <button class="admin-btn small" :disabled="busy" @click="refreshRuns">刷新记录</button>
          </div>
          <ul v-if="runs.length" class="runs">
            <li v-for="run in runs" :key="run.id">
              <span class="admin-status" :class="statusTone(run.value.status)">{{ statusLabels[run.value.status] || run.value.status }}</span> {{ run.value.source }}
              <span class="secondary">{{ new Date(run.value.startedAt).toLocaleString() }} · 新增 {{ run.value.created }} 条</span>
              <span v-if="run.value.errorCode">{{ run.value.errorCode }}</span>
            </li>
          </ul>
        </details>
      </aside>
    </div>
  </section>
</template>

<style scoped>
.jobs-layout { display: grid; grid-template-columns: minmax(0, 2.12fr) minmax(308px, 1fr); align-items: start; gap: 18px; }
.catalog { min-width: 0; scroll-margin-top: 18px; outline: none; }
.toolbar, .actions, .category-list li { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; }
.toolbar { justify-content: space-between; gap: 12px; }
.toolbar h2 { margin: 0; }
.kind-switch {
  display: flex; padding: 3px; gap: 2px; border: 1px solid var(--admin-line); border-radius: 24px;
  background: #e6effbba; box-shadow: inset 0 1px 3px #3f64850a;
}
.kind-switch button {
  padding: 7px 16px; border: 0; border-radius: 22px; color: var(--admin-muted);
  background: transparent; font: 600 14px/1.5 var(--jh-sans);
}
.kind-switch button:hover:enabled { color: var(--admin-accent); }
.kind-switch button[aria-pressed="true"] { background: #fff; color: var(--admin-accent); box-shadow: 0 1px 5px #31548021; }
.hint { margin: 12px 0 16px; color: var(--admin-muted); font-size: 13px; line-height: 1.65; }
.catalog .admin-message { margin-block: 14px; }
.empty-catalog h2 { margin: 14px 0 6px; font-size: 19px; color: var(--jh-ink); }
.empty-catalog p { margin: 0; }
.catalog .admin-table :is(th, td) { padding-inline: 12px; text-align: left; }
.catalog .admin-table th:last-child { text-align: right; }
.catalog .admin-table tbody th { width: 52%; white-space: normal; overflow-wrap: anywhere; line-height: 1.5; }
.catalog td .actions { justify-content: flex-end; flex-wrap: nowrap; }
.secondary { display: block; color: var(--admin-muted); font-size: 12px; font-weight: 400; line-height: 1.6; }
tbody .secondary { margin-top: 3px; }
.revision { font-variant-numeric: tabular-nums; color: var(--admin-muted); }
.tools.admin-panel { min-width: 0; padding-block: 3px; }
.tools :deep(.tool + .tool) { border-top: 1px solid var(--admin-line); }
.tools :deep(.tool[open]) { padding-bottom: 18px; }
.tools :deep(.tool > summary) {
  display: grid; grid-template-columns: auto 1fr auto; align-items: center; gap: 12px;
  padding: 18px 0; font-size: 15px; font-weight: 600; list-style: none; cursor: pointer;
}
.tools :deep(.tool > summary::-webkit-details-marker) { display: none; }
.tools :deep(.tool > summary svg) {
  width: 36px; height: 36px; padding: 8px; color: var(--admin-accent); background: var(--admin-wash);
  border-radius: 11px; fill: none; stroke: currentColor; stroke-width: 1.7; stroke-linejoin: round; stroke-linecap: round;
}
.tools :deep(.tool > summary small) { display: block; margin-top: 4px; color: var(--admin-muted); font-size: 12px; font-weight: 400; }
.tools :deep(.tool[open] > summary), .tools :deep(.tool > summary:hover) { color: var(--admin-accent); }
.tools :deep(.tool > summary::after) {
  content: ''; width: 7px; height: 7px; margin-right: 4px; border: solid #6985a4; border-width: 0 1.5px 1.5px 0;
  transform: rotate(45deg);
}
.tools :deep(.tool[open] > summary::after) { transform: rotate(225deg); }
.tools :deep(.tool > summary:focus-visible) { outline: 2px solid var(--admin-accent); outline-offset: 1px; }
.tools .hint { margin-top: 0; }
.category-form, .category-form label { display: grid; grid-template-columns: minmax(0, 1fr); gap: 10px; }
.category-form label { gap: 5px; font-size: 13px; font-weight: 550; }
.category-form .admin-input { width: 100%; min-width: 0; }
.tools ul { margin: 16px 0 0; padding: 0; list-style: none; max-height: 360px; overflow: auto; }
.tools li { padding: 10px 1px; font-size: 13px; border-top: 1px solid var(--admin-line); overflow-wrap: anywhere; }
.category-list li { justify-content: space-between; }
.category-list li > span { flex: 1 1 84px; }
@media (max-width: 960px) {
  .jobs-layout { grid-template-columns: minmax(0, 1fr); }
  .tools { grid-row: 1; }
  .tools :deep(.tool > summary) { padding: 10px 0; font-size: 14px; gap: 9px; }
  .tools :deep(.tool > summary svg) { width: 30px; height: 30px; padding: 6px; }
  .tools :deep(.tool > summary small) { display: inline; margin-left: 9px; }
}
@media (max-width: 620px) {
  .catalog table, .catalog tbody { display: block; }
  .catalog thead { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); }
  .catalog tr { display: grid; grid-template-columns: auto 1fr auto; gap: 10px; align-items: center; padding: 14px 0; border-bottom: 1px solid var(--admin-line); }
  .catalog .admin-table tbody th { grid-column: 1 / -1; width: auto; }
  .catalog .admin-table tbody tr > :is(th, td) { padding: 0; border: 0; }
  .revision { font-size: 12px; }
  .revision::before { content: '修订 '; }
  .toolbar .actions { flex: 1 1 100%; }
}
@media (max-width: 360px) {
  .catalog tr { grid-template-columns: auto 1fr; }
  .catalog td:last-child { grid-column: 1 / -1; }
  .catalog td .actions { justify-content: flex-start; }
  .tools :deep(.tool > summary small) { display: block; margin: 2px 0 0; }
}
</style>
