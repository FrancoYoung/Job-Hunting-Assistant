<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { useAccountSession } from '@/modules/account'
import ResumeLayout from '../components/ResumeLayout.vue'
import ResumePreview from '../components/ResumePreview.vue'
import { getResume, restoreResume, getResumePdf } from '../api/client'
import type { ResumeView } from '../api/types'
const route = useRoute(), account = useAccountSession()
const view = ref<ResumeView | null>(null), selectedId = ref(''), busy = ref(false), error = ref(''), notice = ref('')
const selected = computed(() => view.value?.versions.find(v => v.id === selectedId.value))
const id = computed(() => typeof route.query.id === 'string' ? route.query.id : '')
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
async function download() { if (!view.value || !selected.value) return; busy.value = true; error.value = ''; try { const blob = await getResumePdf(view.value.id, selected.value.id); const url = URL.createObjectURL(blob); const a = document.createElement('a'); a.href = url; a.download = 'resume-version.pdf'; a.click(); window.setTimeout(() => URL.revokeObjectURL(url), 1000) } catch (e) { error.value = e instanceof Error ? e.message : '导出失败' } finally { busy.value = false } }
watch([id, () => route.query.versionId], () => { view.value = null; selectedId.value = ''; pending = null; notice.value = ''; void load() }, { immediate: true })
watch(account.epoch, () => { serial++; view.value = null; selectedId.value = ''; error.value = ''; notice.value = ''; pending = null })
onBeforeUnmount(() => { serial++ })
</script>
<template>
  <ResumeLayout><template #title>每一份简历，都有迹可循</template><template #description>查看历史版本、恢复内容，或导出指定版本的 PDF。</template>
    <p v-if="error" role="alert" class="error">{{ error }}</p><p v-if="notice" class="success" role="status">{{ notice }}</p><p v-if="busy" class="muted" role="status">正在处理…</p>
    <section v-if="!id" class="card empty-state"><h2>请选择要查看的简历</h2><RouterLink to="/resumes">返回我的简历 →</RouterLink></section>
    <RouterLink v-if="view && !selected" :to="{ path: '/resumes/versions', query: { id: view.id } }">查看这份简历的当前版本</RouterLink>
    <div v-if="view && selected" class="editor-grid"><section class="card"><h2>{{ view.name }}</h2><p class="muted">手动保存更新当前版本的修订；AI 确认和历史恢复创建新版本。</p><label>选择版本<select v-model="selectedId" :disabled="busy"><option v-for="(version, i) in [...view.versions].reverse()" :key="version.id" :value="version.id">{{ view.versions.length - i }} · {{ version.label }}{{ version.id === view.currentVersionId ? '（当前）' : '' }}</option></select></label><p class="muted">创建于 {{ new Date(selected.createdAt).toLocaleString('zh-CN') }}<br>模板：{{ selected.design.templateId }} v{{ selected.design.templateVersion }}<br>事实修订：{{ selected.snapshot.profileRevision }}</p><div class="actions"><button class="primary" :disabled="busy || selected.id === view.currentVersionId" @click="restore">恢复为新版本</button><button :disabled="busy" @click="download">下载此版本 PDF</button><RouterLink :to="{ path: '/resumes/editor', query: { id: view.id } }">编辑当前简历 →</RouterLink></div><p class="muted">恢复使用当时的内容与模板，不会静默改写为最新经历。继续 AI 优化前，请在编辑器核对并刷新经历依据。</p></section><div class="paper-scroll"><ResumePreview :version="selected" /></div></div>
  </ResumeLayout>
</template>
<style scoped src="../workspace.css"></style>
