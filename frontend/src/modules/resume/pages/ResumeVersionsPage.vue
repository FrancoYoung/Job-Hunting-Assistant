<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { useAccountSession } from '@/modules/account'
import type { SavedResumeRevisionV1 } from '../api/contracts-v1'
import { errorMessage, operationId, workspaceApi, type ResumeSummary, type VersionSummary } from '../api/workspace'
import { PreviewController } from '../editor/preview'
import ResumePdfPanel from '../components/ResumePdfPanel.vue'
import '../resume.css'
const route = useRoute(), session = useAccountSession(), preview = new PreviewController(workspaceApi)
const id = computed(() => typeof route.query.id === 'string' ? route.query.id : '')
const summary = ref<ResumeSummary | null>(null), versions = ref<VersionSummary[]>([]), selected = ref<SavedResumeRevisionV1 | null>(null)
const loading = ref(false), selecting = ref(false), restoring = ref(false), error = ref(''), notice = ref(''), confirmRestore = ref(false)
let generation = 0, selection = 0, pendingRestore: { signature: string; id: string } | null = null
const current = computed(() => selected.value?.versionId === summary.value?.currentVersionId && selected.value?.revision === summary.value?.currentRevision)
function clear() { generation++; selection++; summary.value = null; versions.value = []; selected.value = null; preview.dispose(); pendingRestore = null; error.value = ''; notice.value = ''; confirmRestore.value = false; loading.value = false; selecting.value = false; restoring.value = false }
async function select(version: VersionSummary) {
  const ticket = generation, target = ++selection; selecting.value = true; error.value = ''; confirmRestore.value = false
  selected.value = null
  preview.setTarget({ resumeId: id.value, versionId: version.versionId, revision: version.headRevision })
  try {
    const value = await workspaceApi.revision(id.value, version.versionId, version.headRevision)
    if (ticket !== generation || target !== selection) return
    selected.value = value; void preview.existing()
  } catch (cause) { if (ticket === generation && target === selection) error.value = errorMessage(cause) }
  finally { if (ticket === generation && target === selection) selecting.value = false }
}
async function load() {
  clear(); if (!id.value) return
  const ticket = generation; loading.value = true
  try {
    const [view, list] = await Promise.all([workspaceApi.get(id.value), workspaceApi.versions(id.value)])
    if (ticket !== generation) return
    summary.value = view.resume; versions.value = list
    const initial = list.find(item => item.versionId === view.resume.currentVersionId) ?? list[0]
    if (initial) await select(initial)
  } catch (cause) { if (ticket === generation) error.value = errorMessage(cause) }
  finally { if (ticket === generation) loading.value = false }
}
async function restore() {
  if (!summary.value || !selected.value || restoring.value) return
  const ticket = generation, source = selected.value, base = summary.value
  const signature = JSON.stringify([base.currentVersionId, base.currentRevision, source.versionId, source.revision])
  if (pendingRestore?.signature !== signature) pendingRestore = { signature, id: operationId() }
  restoring.value = true; error.value = ''
  try {
    await workspaceApi.restore(base, source, pendingRestore.id)
    if (ticket !== generation) return
    await load(); notice.value = '已复制所选历史内容为新当前版本，原历史仍保留。'
  } catch (cause) { if (ticket === generation) error.value = errorMessage(cause) }
  finally { restoring.value = false }
}
function origin(value: string) { return ({ MANUAL: '手动创建', COPY: '复制简历', RESTORE: '恢复历史', AI_CONFIRMED: '确认 AI 候选', AI_GENERATED: '岗位定向生成' } as Record<string, string>)[value] ?? '已保存版本' }
function date(value: string) { return new Date(value).toLocaleString('zh-CN') }
watch(id, load, { immediate: true })
watch(session.epoch, clear, { flush: 'sync' })
onBeforeUnmount(clear)
</script>
<template>
  <div class="resume-workspace">
    <header class="resume-page-heading"><div><p class="resume-kicker">版本记录</p><h1>{{ summary?.title ?? '简历历史' }}</h1><p class="resume-description">查看已保存版本，恢复时创建新版本，原历史始终保留。</p></div><div class="resume-inline-actions"><RouterLink class="resume-link-button" to="/resumes">返回列表</RouterLink><RouterLink v-if="id" class="resume-link-button" :to="{ path: '/resumes/editor', query: { id } }">继续编辑</RouterLink></div></header>
    <p v-if="error" class="resume-error" role="alert">{{ error }} <button class="resume-small" @click="load">重新读取</button></p><p v-if="notice" class="resume-success" role="status">{{ notice }}</p>
    <p v-if="loading" class="resume-hint" role="status">正在读取版本记录…</p>
    <div v-else-if="!versions.length" class="resume-empty"><h2>还没有已保存版本</h2><p>先在编辑器中保存完整正文，首版会出现在这里。</p><RouterLink v-if="id" :to="{ path: '/resumes/editor', query: { id } }">填写简历</RouterLink><RouterLink v-else to="/resumes">选择一份简历</RouterLink></div>
    <div v-else class="resume-version-grid">
      <aside aria-label="版本列表"><button v-for="(version, index) in versions" :key="version.versionId" type="button" class="resume-version-button" :class="{ active: selected?.versionId === version.versionId }" :disabled="restoring" @click="select(version)"><strong>版本 {{ versions.length - index }}</strong><span v-if="version.versionId === summary?.currentVersionId" class="resume-pill">当前</span><br />{{ origin(version.origin) }}<br /><small>{{ date(version.createdAt) }}</small></button><p class="resume-hint">每个版本显示其最新保存修订。旧修订仍由服务器保留，导出始终绑定具体修订。</p></aside>
      <div>
        <p v-if="selecting" class="resume-hint" role="status">正在读取所选版本…</p>
        <template v-else-if="selected">
          <section class="resume-card resume-version-content"><div class="resume-section-heading"><h2>{{ current ? '当前已保存内容' : '所选历史内容' }}</h2><button class="resume-secondary" :disabled="restoring" @click="confirmRestore = true">恢复为新版本</button></div>
            <div v-if="confirmRestore" class="resume-note"><p>将把此修订完整复制为新的当前版本，现有版本和历史不会被覆盖。</p><div class="resume-inline-actions"><button class="resume-primary" :disabled="restoring" @click="restore">{{ restoring ? '恢复中…' : '确认恢复' }}</button><button class="resume-small" :disabled="restoring" @click="confirmRestore = false">取消</button></div></div>
            <h2>{{ selected.document.header.name }}</h2><p class="resume-hint">{{ selected.document.header.headline }} · 修订 {{ selected.revision.slice(0, 8) }}</p>
            <div v-for="section in selected.document.sections" :key="section.sectionId"><h3>{{ section.title }}</h3><div v-for="entry in section.entries" :key="entry.entryId"><p><strong>{{ entry.title }}</strong> <span class="resume-hint">{{ entry.period }}</span><br /><span class="resume-hint">{{ entry.subtitle }}</span></p><ul><li v-for="(bullet, index) in entry.bullets" :key="index">{{ bullet.text }}</li></ul></div></div>
          </section>
          <ResumePdfPanel :preview="preview" :can-generate="true" :historical="!current" />
        </template>
      </div>
    </div>
  </div>
</template>
