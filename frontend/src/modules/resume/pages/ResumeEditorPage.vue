<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { onBeforeRouteLeave, onBeforeRouteUpdate, useRoute, useRouter } from 'vue-router'
import { useAccountSession } from '@/modules/account'
import { workspaceApi } from '../api/workspace'
import ResumeDocumentForm from '../components/ResumeDocumentForm.vue'
import ResumePdfPanel from '../components/ResumePdfPanel.vue'
import ResumeGenerationPanel from '../components/ResumeGenerationPanel.vue'
import ResumeAiPanel from '../components/ResumeAiPanel.vue'
import ResumePhotoPanel from '../components/ResumePhotoPanel.vue'
import type { GenerationTask } from '../api/generation'
import { EditorController } from '../editor/controller'
import '../resume.css'
const route = useRoute(), router = useRouter(), session = useAccountSession(), editor = new EditorController(workspaceApi)
const id = computed(() => typeof route.query.id === 'string' ? route.query.id : '')
const generationTaskId = computed(() => typeof route.query.generation === 'string' ? route.query.generation : undefined)
const candidateTaskId = computed(() => typeof route.query.candidate === 'string' ? route.query.candidate : undefined)
const scoreTaskId = computed(() => typeof route.query.score === 'string' ? route.query.score : undefined)
function generationReceived(task: GenerationTask) {
  if (task.resumeId === id.value && route.query.generation !== task.taskId)
    void router.replace({ query: { ...route.query, generation: task.taskId } })
}
function aiTaskReceived(kind: 'candidate' | 'score', taskId: string) {
  if (editor.saved?.resumeId === id.value && route.query[kind] !== taskId)
    void router.replace({ query: { ...route.query, [kind]: taskId } })
}
const dirty = computed(() => editor.dirty), confirmLeave = ref(false)
let decision: ((value: boolean) => void) | null = null
function askLeave(): boolean | Promise<boolean> {
  if (!dirty.value) return true
  confirmLeave.value = true
  return new Promise(resolve => { decision = resolve })
}
function settle(value: boolean) { confirmLeave.value = false; decision?.(value); decision = null }
async function reload() { if (await askLeave()) await editor.load(id.value) }
async function reloadAndPreview() { if (await askLeave()) { await editor.load(id.value); if (editor.saved) void editor.preview.generate() } }
function beforeUnload(event: BeforeUnloadEvent) { if (dirty.value) { event.preventDefault(); event.returnValue = '' } }
window.addEventListener('beforeunload', beforeUnload)
onBeforeRouteLeave(askLeave)
onBeforeRouteUpdate((to) => to.query.id === route.query.id ? true : askLeave())
watch(id, value => { if (value) void editor.load(value); else editor.clear() }, { immediate: true })
watch(session.epoch, () => { editor.clear(); settle(true) }, { flush: 'sync' })
onBeforeUnmount(() => { editor.clear(); window.removeEventListener('beforeunload', beforeUnload); settle(false) })
</script>
<template>
  <div class="resume-workspace">
    <header class="resume-page-heading"><div><p class="resume-kicker">简历工作台</p><h1>{{ editor.state.view?.resume.title ?? '编辑简历' }}</h1><p class="resume-description">正文单独保存，PDF 按已保存的内容生成。</p></div><div class="resume-inline-actions"><RouterLink class="resume-link-button" to="/resumes">返回列表</RouterLink><RouterLink v-if="id" class="resume-link-button" :to="{ path: '/resumes/versions', query: { id } }">历史版本</RouterLink></div></header>
    <section v-if="confirmLeave" class="resume-card" role="dialog" aria-modal="true" aria-label="未保存修改"><h2>还有未保存修改</h2><p>继续离开或重新载入会丢弃这些本地输入。</p><div class="resume-inline-actions"><button class="resume-secondary" @click="settle(false)">继续编辑</button><button class="resume-secondary danger" @click="settle(true)">放弃修改并继续</button></div></section>
    <p v-if="editor.state.error" role="alert" class="resume-error">{{ editor.state.error }} <button v-if="id && !editor.state.loading" class="resume-small" @click="reload">重新载入服务器内容</button></p>
    <p v-if="editor.state.loading" class="resume-hint" role="status">正在读取简历…</p>
    <div v-else-if="!editor.state.view" class="resume-empty"><h2>请选择一份简历</h2><RouterLink to="/resumes">前往我的简历</RouterLink></div>
    <template v-else>
      <ResumeGenerationPanel v-if="!editor.saved || generationTaskId" :resume-id="id" :initial-task-id="generationTaskId" :saved="!!editor.saved" :dirty="dirty" @task="generationReceived" @load-saved="reload" />
      <div class="resume-savebar"><span class="resume-hint" role="status">{{ editor.state.saving ? '正在保存提交时的内容…' : dirty ? '有未保存修改' : editor.saved ? '所有修改已保存' : '尚未保存正文' }}</span><div class="resume-inline-actions"><button type="button" class="resume-secondary" :disabled="editor.state.saving" @click="editor.save(false)">保存</button><button type="button" class="resume-primary" :disabled="editor.state.saving" @click="editor.save(true)">保存并更新预览</button></div></div>
      <p v-if="editor.state.notice" class="resume-success" role="status">{{ editor.state.notice }}</p>
      <div class="resume-editor-grid"><ResumeDocumentForm :model="editor.state.draft" /><ResumePdfPanel :preview="editor.preview" :dirty="dirty" :can-generate="!!editor.saved" /></div>
      <ResumeAiPanel v-if="editor.saved" :saved="editor.saved" :dirty="dirty" :saving="editor.state.saving" :candidate-task-id="candidateTaskId" :score-task-id="scoreTaskId" @task="aiTaskReceived" @load-saved="reloadAndPreview" />
      <ResumePhotoPanel v-if="editor.saved" :saved="editor.saved" :dirty="dirty" :saving="editor.state.saving" @load-saved="reloadAndPreview" />
      <p class="resume-hint">手工新增与改写不会自动成为已确认事实；AI 候选、评分和照片按服务实际就绪状态开放。</p>
    </template>
  </div>
</template>
