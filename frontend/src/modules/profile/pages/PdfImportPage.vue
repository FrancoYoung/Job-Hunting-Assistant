<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, shallowRef, watch } from 'vue'
import { useRoute, useRouter, RouterLink } from 'vue-router'
import ProfileLayout from '../components/ProfileLayout.vue'
import ImportCandidateReview from '../components/ImportCandidateReview.vue'
import { useProfileSync } from '../composables/useProfileSync'
import { useProfileDraft } from '../composables/useProfileDraft'
import { parseText, applyPreview, type ImportSelection } from '../domain/text-import'
import { readBackup } from '../domain/guest-storage'
import { ApiError, request } from '@/shared/api/http'
import { useAccountSession } from '@/modules/account'
import { previewTextImport, uploadPdf, loadOriginals, deleteOriginal, originalDownloadUrl } from '../api/client'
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
const aiAvailable = ref(false), useAi = ref(false)
const pdfImportId = ref<string>()
let loadedFromPdf = false
onMounted(async () => {
  try {
    const capabilities = await request<{ pdfUpload: boolean; aiParsing?: boolean }>('/api/profile/import-capabilities')
    pdfReady.value = capabilities.pdfUpload === true; aiAvailable.value = capabilities.aiParsing === true; useAi.value = aiAvailable.value
  }
  catch { pdfReady.value = false }
  finally { loadingCapabilities.value = false }
})
watch(account.epoch, () => {
  originals.value = null; deleting.value = null
  if (loadedFromPdf || useAi.value) {
    text.value = ''; preview.value = null; uploadWarnings.value = []; loadedFromPdf = false; pdfImportId.value = undefined
    error.value = '身份已变化，已关闭此前账号或游客空间的解析预览。已加入的本机草稿仍保留。'
  }
})
const accepted = ref(false)
const sync = useProfileSync()
const pendingContent = computed(() => !accepted.value && (Boolean(text.value.trim()) || preview.value !== null || busy.value))
function showPreview(value: ImportPreview) { accepted.value = false; preview.value = value }
function invalidate() { preview.value = null; loadedFromPdf = false; pdfImportId.value = undefined; accepted.value = false }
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
    const result = await uploadPdf(file, useAi.value)
    if (!active || epoch !== account.epoch.value) return
    text.value = result.text; showPreview(result.preview)
    loadedFromPdf = true
    pdfImportId.value = result.original.importId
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
async function parse() {
  error.value = ''; uploadWarnings.value = []; busy.value = true
  const epoch = account.epoch.value, value = text.value
  try {
    let result: ImportPreview
    if (useAi.value) {
      try { result = await previewTextImport(value, true) }
      catch {
        result = parseText(value); result.method = 'RULES_FALLBACK'
        result.warnings.push('智能拆分暂不可用，已保留规则候选；原文和已有经历未被覆盖。')
      }
    } else result = parseText(value)
    if (!active || epoch !== account.epoch.value) return
    if (pdfImportId.value) result.experiences = result.experiences.map(entry => ({ ...entry, source: { ...entry.source, origin: 'PDF_IMPORT', importId: pdfImportId.value } }))
    showPreview(result)
  }
  catch (e) { error.value = e instanceof Error ? e.message : '解析失败' }
  finally { busy.value = false }
}
async function apply(review: ImportPreview, selection: ImportSelection, confirmed: boolean) {
  if (!selection.factIds.length && !selection.basics.length || busy.value) return
  busy.value = true; error.value = ''
  const epoch = account.epoch.value
  try {
    const next = applyPreview(copy(), review, selection, confirmed)
    replace(next)
    const saved = await sync.flush()
    if (!active || epoch !== account.epoch.value) return
    if (!saved) { error.value = sync.error.value || '所选内容已留在本机草稿，但尚未完成保存。请在“保存与恢复”中核对差异后重试。'; return }
    accepted.value = true; await router.push(libraryLocation())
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
  <ProfileLayout title="导入简历" description="上传 PDF 或粘贴简历原文，核对后将选中的内容保存到经历库。" :pending-content="pendingContent">
    <p v-if="loadingCapabilities" class="note" role="status">正在确认 PDF 导入服务…</p>
    <p v-else-if="!pdfReady" class="note">当前无法使用 PDF 导入服务。可以粘贴简历文字或<RouterLink :to="libraryLocation()">直接填写经历</RouterLink>，已有草稿会保留。</p>
    <p v-else class="note">可以上传文字型 PDF，提取结果会先作为待核对候选。原文未明确的信息留空，可以在导入时一次确认所选经历。</p>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <div class="note parsing-options"><label class="check"><input v-model="useAi" type="checkbox" :disabled="!aiAvailable || busy">使用智能拆分</label><p class="small">{{ aiAvailable ? '开启后，提取的简历文字会发送至已配置的 DeepSeek 服务进行分类与拆分。关闭时使用本机 / 服务端规则拆分。' : '智能拆分尚未配置，当前使用规则拆分；仍可编辑、拆分和合并候选。' }}</p></div>
    <div class="import-options">
    <div class="card pdf-upload">
      <h2>上传 PDF 到{{ account.isAuthenticated.value ? '当前账号' : '游客空间' }}</h2>
      <p class="small">文字型 PDF，最多 10 MiB、20 页。原件保存在当前{{ account.isAuthenticated.value ? '账号' : '游客空间，资料迁移成功后归属登录账号' }}；扫描或加密文件请手工填写。</p>
      <label class="check"><input v-model="uploadConfirmed" type="checkbox" :disabled="busy || !pdfReady">我同意将所选 PDF 上传并保存在当前资料空间</label>
      <label class="file-label">选择 PDF<input type="file" accept=".pdf,application/pdf" :disabled="!uploadConfirmed || busy || !pdfReady" @change="selectPdf"></label>
      <p v-if="busy" role="status" class="small">正在处理，请稍候。智能拆分通常需要数十秒，期间原文会保留。</p>
      <p v-for="warning in uploadWarnings" :key="warning" class="note">{{ warning }}</p>
    </div>
    <div class="card">
      <h2>粘贴简历文字</h2>
      <p class="small">可识别教育、项目、实习等分类，并继续拆分其中的多段经历。未明确的信息保持空白。</p>
      <label>简历原文<textarea v-model="text" :disabled="busy" rows="8" maxlength="30000" placeholder="姓名：虚构同学&#10;邮箱：student@example.invalid&#10;教育背景&#10;示例大学 软件工程本科&#10;课程项目&#10;课程选课系统&#10;负责前端页面。" @input="invalidate"></textarea></label>
      <div class="actions"><button class="primary-button" :disabled="!text.trim() || busy" @click="parse">生成待核对候选</button><span class="small">{{ text.length }} / 30000 字</span></div>
    </div>
    </div>
    <ImportCandidateReview v-if="preview" :preview="preview" :document="state.document" :busy="busy || sync.busy.value" :pdf-import-id="pdfImportId" @apply="apply" @cancel="preview = null" />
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
.import-options { display: grid; grid-template-columns: minmax(0,.85fr) minmax(0,1.15fr); align-items: start; gap: 22px; margin-top: 20px; }
.import-options > .card { margin: 0; }
.import-options h2 { margin: 0; font: 650 23px/1.4 var(--jh-serif); }
.import-options .pdf-upload { border-color: #cbdfea; background: #f4f9fd; }
summary { cursor: pointer; font-size: 14px; color: var(--jh-accent); }
details h2 { margin-top: 22px; }
.import-submit { position: sticky; bottom: 10px; z-index: 4; padding: 14px; border: 1px solid var(--jh-line); border-radius: 8px; background: white; }
</style>
