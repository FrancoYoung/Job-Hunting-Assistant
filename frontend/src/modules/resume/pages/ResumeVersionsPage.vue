<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { useAccountSession, useJobJourney } from '@/modules/account'
import ResumeLayout from '../components/ResumeLayout.vue'
import ResumePreview from '../components/ResumePreview.vue'
import { getResume, restoreResume, getResumePdfFile } from '../api/client'
import { pdfSummary, startPdfDownload } from '../model/pdf'
import { templates } from '../model/templates'
import type { ResumeView } from '../api/types'
const route = useRoute(), account = useAccountSession(), journey = useJobJourney()
const view = ref<ResumeView | null>(null), selectedId = ref(''), busy = ref(false), error = ref(''), notice = ref('')
const selected = computed(() => view.value?.versions.find(v => v.id === selectedId.value))
const id = computed(() => typeof route.query.id === 'string' ? route.query.id : typeof route.query.resumeId === 'string' ? route.query.resumeId : '')
function templateLabel(templateId: string) {
  return templates.find(t => t.id === templateId)?.name || templateId
}
let serial = 0, pending: { versionId: string; requestId: string } | null = null
async function load() {
  const run = ++serial, requestedVersion = route.query.versionId
  if (!id.value) { busy.value = false; return }
  busy.value = true; error.value = ''
  try {
    const value = await getResume(id.value)
    if (run !== serial) return
    view.value = value
    if (requestedVersion !== undefined && !value.versions.some(v => v.id === requestedVersion)) {
      selectedId.value = ''; error.value = '链接指定的简历版本已不可用。'; return
    }
    selectedId.value = typeof requestedVersion === 'string' ? requestedVersion : value.currentVersionId
  } catch (e) { if (run === serial) error.value = e instanceof Error ? e.message : '版本读取失败' }
  finally { if (run === serial) busy.value = false }
}
async function restore() {
  if (!view.value || !selected.value) return
  busy.value = true; error.value = ''; notice.value = ''
  const run = serial
  if (pending?.versionId !== selected.value.id) pending = { versionId: selected.value.id, requestId: crypto.randomUUID() }
  try { const value = await restoreResume(view.value.id, view.value.revision, selected.value.id, pending.requestId); if (run !== serial) return; view.value = value; selectedId.value = value.currentVersionId; pending = null; notice.value = '已用历史内容创建新的当前版本，历史记录保留。' }
  catch (e) { if (run === serial) error.value = e instanceof Error ? e.message : '恢复失败' } finally { if (run === serial) busy.value = false }
}
async function download() {
  if (busy.value || !view.value || !selected.value) return
  busy.value = true; error.value = ''; notice.value = ''
  const run = serial, { id, name } = view.value, { snapshot, label } = selected.value
  try {
    const pdf = await getResumePdfFile(id, snapshot.versionId, snapshot.revision)
    if (run !== serial || selected.value?.snapshot.revision !== snapshot.revision) return
    startPdfDownload(pdf, (name || '个人简历') + '-' + label)
    notice.value = (pdf.current ? '已发起当前版本下载。' : '已发起历史版本下载，向导进度不变。') + pdfSummary(pdf)
    const progress = journey.state.value
    if (pdf.current && progress.active && progress.resumeId === id && snapshot.targetId && progress.targetId === snapshot.targetId) {
      journey.resume(id, snapshot.versionId, snapshot.targetId, pdf.revision)
      journey.exported(id, snapshot.versionId, snapshot.targetId, pdf.revision)
    }
  } catch (e) { if (run === serial) error.value = e instanceof Error ? e.message : '导出失败' }
  finally { if (run === serial) busy.value = false }
}
watch(selectedId, () => { notice.value = '' }, { flush: 'sync' })
watch([id, () => route.query.versionId], () => { view.value = null; selectedId.value = ''; pending = null; notice.value = ''; void load() }, { immediate: true })
watch(account.epoch, () => { serial++; busy.value = false; view.value = null; selectedId.value = ''; error.value = ''; notice.value = ''; pending = null })
onBeforeUnmount(() => { serial++ })
</script>
<template>
  <ResumeLayout>
    <template #title>简历版本</template>
    <template #description>查看已保存的版本，核对内容或下载对应的 PDF。</template>
    <p v-if="error" role="alert" class="error">{{ error }} <button :disabled="busy" @click="load">重新读取版本</button></p>
    <p v-if="notice" role="status" class="success">{{ notice }}</p>
    <p v-if="busy" role="status" class="muted">正在处理…</p>
    <section v-if="!id" class="card empty-state">
      <h2>请选择要查看的简历</h2>
      <RouterLink to="/resumes">返回我的简历 →</RouterLink>
    </section>
    <RouterLink v-if="view && !selected" :to="{ path: '/resumes/versions', query: { id: view.id } }">查看这份简历的当前版本</RouterLink>
    <div v-if="view && selected" class="editor-grid">
      <section class="card">
        <h2>{{ view.name }}</h2>
        <label>选择版本
          <select v-model="selectedId" :disabled="busy">
            <option v-for="(version, i) in [...view.versions].reverse()" :key="version.id" :value="version.id">
              {{ view.versions.length - i }} · {{ version.label }}{{ version.id === view.currentVersionId ? '（当前）' : '' }}
            </option>
          </select>
        </label>
        <dl class="version-facts">
          <dt>创建时间</dt><dd>{{ new Date(selected.createdAt).toLocaleString('zh-CN') }}</dd>
          <dt>简历模板</dt><dd>{{ templateLabel(selected.design.templateId) }}</dd>
          <dt>内容语言</dt><dd>{{ selected.snapshot.language === 'en' ? '英文' : '中文' }}</dd>
        </dl>
        <div class="actions">
          <button :disabled="busy" @click="download">下载此版本 PDF</button>
          <button :disabled="busy || selected.id === view.currentVersionId" @click="restore">恢复为新版本</button>
          <RouterLink :to="{ path: '/resumes/editor', query: { id: view.id } }">编辑当前简历 →</RouterLink>
        </div>
        <p class="muted version-help">手动保存会更新当前版本。采纳 AI 修改或恢复历史内容会生成新版本。恢复时沿用当时的内容和模板，继续 AI 优化前请在工作台核对经历依据。</p>
      </section>
      <section class="card version-preview" aria-labelledby="version-preview-title">
        <h2 id="version-preview-title">版本预览</h2>
        <div class="paper-scroll"><ResumePreview :version="selected" /></div>
      </section>
    </div>
  </ResumeLayout>
</template>
<style scoped src="../workspace.css"></style>
<style scoped>
.version-facts { display: grid; grid-template-columns: max-content minmax(0, 1fr); gap: 8px 14px; padding-block: 16px; border-block: 1px solid var(--studio-line); font-size: 13px; line-height: 1.65; }
.version-facts dt { color: var(--studio-muted); }
.version-facts dd { margin: 0; overflow-wrap: anywhere; }
.version-help { margin: 16px 0 0; }
.version-preview { padding: 16px; }
.version-preview h2 { font-size: 16px; margin-bottom: 12px; }
.version-preview .paper-scroll { max-height: calc(100dvh - 145px); }
</style>
