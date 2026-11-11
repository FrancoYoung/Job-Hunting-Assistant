<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, shallowRef, watch } from 'vue'
import { useRoute, useRouter, RouterLink } from 'vue-router'
import ProfileLayout from '../components/ProfileLayout.vue'
import { useProfileSync } from '../composables/useProfileSync'
import { useProfileDraft } from '../composables/useProfileDraft'
import { parseText, applyPreview, selectAll, type ImportSelection } from '../domain/text-import'
import { moduleLabels } from '../domain/profile'
import { readBackup } from '../domain/guest-storage'
import { ApiError, request } from '@/shared/api/http'
import { useAccountSession } from '@/modules/account'
import { uploadPdf, loadOriginals, deleteOriginal, originalDownloadUrl } from '../api/client'
import type { ImportPreview, PdfOriginal } from '../api/types'
const router = useRouter(), route = useRoute()
const libraryLocation = () => ({ path: '/profile', query: typeof route.query.targetId === 'string' ? { targetId: route.query.targetId } : {} })
const account = useAccountSession()
let active = true
onBeforeUnmount(() => { active = false })
const { state, copy, replace } = useProfileDraft()
const text = ref('')
const preview = shallowRef<ImportPreview | null>(null)
const error = ref('')
const restoreConfirmed = ref(false)
const uploadConfirmed = ref(false)
const busy = ref(false)
const originals = shallowRef<PdfOriginal[] | null>(null)
const deleting = ref<string | null>(null)
const uploadWarnings = ref<string[]>([])
const pdfReady = ref(false)
const loadingCapabilities = ref(true)
let loadedFromPdf = false
onMounted(async () => {
  try { pdfReady.value = (await request<{ pdfUpload: boolean }>('/api/profile/import-capabilities')).pdfUpload === true }
  catch { pdfReady.value = false }
  finally { loadingCapabilities.value = false }
})
watch(account.epoch, () => {
  originals.value = null; deleting.value = null
  if (loadedFromPdf) {
    text.value = ''; preview.value = null; uploadWarnings.value = []; loadedFromPdf = false
    error.value = '身份已变化，已关闭此前账号或游客空间的解析预览。已加入的本机草稿仍保留。'
  }
})
const selection = ref<ImportSelection>({ basics: [], factIds: [] })
const basicLabels = { name: '姓名', phone: '联系电话', email: '邮箱', city: '所在城市' } as const
const accepted = ref(false), confirmSelected = ref(false)
const sync = useProfileSync()
const selectedCount = computed(() => selection.value.factIds.length + selection.value.basics.length)
const pendingContent = computed(() => !accepted.value && (Boolean(text.value.trim()) || preview.value !== null || busy.value))
function chooseAll() {
  if (!preview.value) return
  selection.value = selectAll(preview.value)
  selection.value.basics = selection.value.basics.filter(key => preview.value!.basics[key] && !state.document.basics[key].trim())
}
function showPreview(value: ImportPreview) { confirmSelected.value = false; preview.value = value; chooseAll() }
function failure(e: unknown): string {
  if (e instanceof ApiError && ([401, 403, 501].includes(e.status) || e.code === 'INVALID_RESPONSE'))
    return '当前无法使用账号 PDF 服务，请检查登录状态或稍后重试。你可以继续粘贴文字或手工填写；已有草稿保留。'
  if (e instanceof TypeError) return '暂时无法连接账号服务，请稍后重试；已有草稿保留。'
  return e instanceof Error ? e.message : '操作失败，请重试；已有草稿保留。'
}
async function selectPdf(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  if (!file || !uploadConfirmed.value) return
  busy.value = true; error.value = ''; uploadWarnings.value = []
  const epoch = account.epoch.value
  try {
    if (!file.size) throw new Error('PDF 文件为空。')
    if (file.size > 10 * 1024 * 1024) throw new Error('PDF 不能超过 10 MiB，请压缩文件或手工填写。')
    if (!file.name.toLowerCase().endsWith('.pdf')) throw new Error('请选择 PDF 文件。')
    const result = await uploadPdf(file)
    if (!active || epoch !== account.epoch.value) return
    text.value = result.text; showPreview(result.preview)
    loadedFromPdf = true
    uploadWarnings.value = [...result.warnings, ...(result.partial ? ['部分文字已提取，请按原文补齐后再确认。'] : [])]
    // Preserve the successful result even if a later list refresh fails.
    originals.value = [result.original, ...(originals.value ?? []).filter(v => v.importId !== result.original.importId)]
  } catch (e) { error.value = failure(e) }
  finally { busy.value = false; input.value = '' }
}
async function refreshOriginals() {
  busy.value = true; error.value = ''
  const epoch = account.epoch.value
  try { const loaded = await loadOriginals(); if (active && epoch === account.epoch.value) originals.value = loaded }
  catch (e) { error.value = failure(e) }
  finally { busy.value = false }
}
async function removeOriginal(importId: string) {
  busy.value = true; error.value = ''
  try { await deleteOriginal(importId); originals.value = (originals.value ?? []).filter(v => v.importId !== importId); deleting.value = null }
  catch (e) { error.value = failure(e) }
  finally { busy.value = false }
}
function parse() {
  error.value = ''; preview.value = null; uploadWarnings.value = []; loadedFromPdf = false
  try { showPreview(parseText(text.value)) }
  catch (e) { error.value = e instanceof Error ? e.message : '解析失败' }
}
async function apply() {
  if (!preview.value || !selectedCount.value || busy.value) return
  busy.value = true; error.value = ''
  try {
    const next = applyPreview(copy(), preview.value, selection.value, confirmSelected.value)
    replace(next); accepted.value = true; await sync.save(); await router.push(libraryLocation())
  }
  catch (e) { error.value = e instanceof Error ? e.message : '加入经历库失败' }
  finally { busy.value = false }
}
async function restore(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  if (!file || busy.value) return
  busy.value = true; error.value = ''
  try {
    const parsed = await readBackup(file)
    if (!active) return
    const current = copy(); replace({ ...parsed, profileId: current.profileId, revision: current.revision, migrationKeys: [] })
    accepted.value = true; await router.push(libraryLocation())
  } catch (e) { error.value = e instanceof Error ? e.message : '备份读取失败，当前草稿未修改。' }
  finally { input.value = ''; busy.value = false }
}
</script>
<template>
  <ProfileLayout title="把已有简历，变成可复用的经历" description="上传 PDF 或粘贴文字 → 核对并选择内容 → 一次保存到经历库。" :pending-content="pendingContent">
    <p v-if="loadingCapabilities" class="note" role="status">正在确认 PDF 导入服务…</p>
    <p v-else-if="!pdfReady" class="note">当前无法使用 PDF 导入服务。可以粘贴简历文字或<RouterLink :to="libraryLocation()">直接填写经历</RouterLink>，已有草稿会保留。</p>
    <p v-else class="note">可以上传文字型 PDF，提取结果会先作为待核对候选。原文未明确的信息留空，可以在导入时一次确认所选经历。</p>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <div class="import-options">
    <div class="card pdf-upload">
      <span class="method-label">方式一 · 推荐</span><h2>上传 PDF 到{{ account.isAuthenticated.value ? '当前账号' : '游客空间' }}</h2>
      <p class="small">文字型 PDF，最多 10 MiB、20 页。原件保存在当前{{ account.isAuthenticated.value ? '账号' : '游客空间，资料迁移成功后归属登录账号' }}；扫描或加密文件请手工填写。</p>
      <label class="check"><input v-model="uploadConfirmed" type="checkbox" :disabled="busy || !pdfReady">我同意将所选 PDF 上传并保存在当前资料空间</label>
      <label class="file-label">选择 PDF<input type="file" accept=".pdf,application/pdf" :disabled="!uploadConfirmed || busy || !pdfReady" @change="selectPdf"></label>
      <p v-if="busy" role="status" class="small">正在上传或提取文字，请稍候…</p>
      <p v-for="warning in uploadWarnings" :key="warning" class="note">{{ warning }}</p>
    </div>
    <div class="card">
      <span class="method-label">方式二</span><h2>粘贴简历文字</h2>
      <p class="small">独立一行写“教育背景”“课程项目”“项目经历”等标题；姓名、电话和邮箱使用“姓名：…”这样的标记。未明确的字段留空，文字只在本机处理。</p>
      <label>简历原文<textarea v-model="text" :disabled="busy" rows="8" maxlength="30000" placeholder="姓名：虚构同学&#10;邮箱：student@example.invalid&#10;教育背景&#10;示例大学 软件工程本科&#10;课程项目&#10;课程选课系统&#10;负责前端页面。" @input="preview = null; loadedFromPdf = false; selection = { basics: [], factIds: [] }"></textarea></label>
      <div class="actions"><button class="primary-button" :disabled="!text.trim() || busy" @click="parse">生成待核对候选</button><span class="small">{{ text.length }} / 30000 字</span></div>
    </div>
    </div>
    <div v-if="preview" class="card">
      <h2>核对解析结果</h2><p v-for="warning in preview.warnings" :key="warning" class="note">{{ warning }}</p>
      <p class="small">先选择要导入的内容并检查原文。可以一次确认所选经历，也可以先保留为待核对。</p>
      <div class="actions"><button class="secondary-button" :disabled="busy" @click="chooseAll">选择全部可导入内容</button><button class="secondary-button" :disabled="busy" @click="selection = { basics: [], factIds: [] }">取消全部选择</button></div>
      <dl v-for="(label, key) in basicLabels" :key="key"><dt>{{ label }}</dt><dd>
        <label v-if="preview.basics[key]" class="check"><input v-model="selection.basics" type="checkbox" :value="key" :disabled="busy || Boolean(state.document.basics[key].trim())">导入{{ label }}：{{ preview.basics[key] }}</label>
        <span v-else>未明确，保持空白</span>
        <p v-if="state.document.basics[key].trim()" class="small">草稿已有{{ label }}：{{ state.document.basics[key] }}，本次保留。</p>
      </dd></dl>
      <article v-for="entry in preview.experiences" :key="entry.factId">
        <label class="check"><input v-model="selection.factIds" type="checkbox" :value="entry.factId" :disabled="busy">导入{{ moduleLabels[entry.module] }}：{{ entry.title }}</label><pre>{{ entry.originalText }}</pre>
      </article>
      <p class="small">仅补齐选择的空白基本信息，保留已有内容。相同事实不会重复添加；未确认的经历将保持待核对状态。</p>
      <label class="check"><input v-model="confirmSelected" type="checkbox" :disabled="busy">我已逐项核对所选经历，均为真实内容，导入后可用于简历</label>
      <div class="actions import-submit"><button class="primary-button" :disabled="!selectedCount || busy || sync.busy.value" @click="apply">{{ confirmSelected ? `确认并保存所选 ${selectedCount} 项` : `导入所选 ${selectedCount} 项为待核对` }}</button><button class="secondary-button" :disabled="busy" @click="preview = null; selection = { basics: [], factIds: [] }">取消候选</button></div>
    </div>
    <details class="card"><summary>管理已上传的原文件</summary>
      <h2>当前空间原文件</h2><p class="small">删除原件后，已保存的经历及历史依据仍保留。仅当前账号或游客空间可以读取或删除原件。</p>
      <button class="secondary-button" :disabled="busy" @click="refreshOriginals">读取当前原文件</button>
      <p v-if="originals?.length === 0" class="small">当前资料空间没有保存的原文件。</p>
      <article v-for="original in originals" :key="original.importId">
        <h3>{{ original.fileName }}</h3><p class="small">{{ original.pageCount }} 页 · {{ (original.size / 1024).toFixed(1) }} KiB</p>
        <div class="actions"><a :href="originalDownloadUrl(original.importId)">下载原件</a><button class="danger-button" :disabled="busy" @click="deleting = original.importId">删除原件</button></div>
        <div v-if="deleting === original.importId" class="note">
          <p>确认删除“{{ original.fileName }}”？删除后无法恢复原文件，经历内容仍保留。</p>
          <div class="actions"><button class="danger-button" :disabled="busy" @click="removeOriginal(original.importId)">确认删除原件</button><button class="secondary-button" :disabled="busy" @click="deleting = null">取消</button></div>
        </div>
      </article>
    </details>
    <details class="card"><summary>恢复 JSON 备份</summary>
      <h2>恢复本机备份</h2><p class="small">选择不超过 16 MiB 的 JSON 备份。恢复将替换当前页面草稿，请先在经历库导出当前资料。读取后仍需保存本机草稿。</p>
      <label class="check"><input v-model="restoreConfirmed" type="checkbox">我确认用备份替换当前页面草稿</label>
      <label class="file-label">选择 JSON 备份<input type="file" accept=".json,application/json" :disabled="!restoreConfirmed || busy" @change="restore"></label>
    </details>
  </ProfileLayout>
</template>
<style scoped>
dl { display: grid; grid-template-columns: 100px 1fr; gap: 12px; }
dd { margin: 0; overflow-wrap: anywhere; }
.file-label { margin-top: 18px; }
.import-options{display:grid;grid-template-columns:minmax(0,.8fr) minmax(0,1.2fr);gap:20px}.import-options>.card{margin:0!important}.import-options{margin-top:20px}.method-label{display:block;font-size:11px;color:#7d9670;letter-spacing:1px;margin-bottom:14px}.pdf-upload{background:#f5f9f1!important}summary{cursor:pointer;font-size:14px;color:#4b6e48}details h2{margin-top:22px}@media(max-width:800px){.import-options{grid-template-columns:1fr}}
</style>

<style scoped>.import-submit{position:sticky;bottom:10px;background:#fff;padding:14px;border:1px solid #d1e0d6;border-radius:9px;z-index:4}</style>
