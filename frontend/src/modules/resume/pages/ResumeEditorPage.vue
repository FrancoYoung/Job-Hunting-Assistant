<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { onBeforeRouteLeave, useRoute } from 'vue-router'
import { useAccountSession } from '@/modules/account'
import { ResumeCopilotPanel, type CopilotResult } from '@/modules/ai-tools'
import { JobsTargetPicker, getTargetDetails, type JobTargetDetails } from '@/modules/jobs'
import type { ConfirmedProfile, Experience } from '@/modules/profile'
import ResumeLayout from '../components/ResumeLayout.vue'
import TemplateGallery from '../components/TemplateGallery.vue'
import ResumePreview from '../components/ResumePreview.vue'
import { getResume, getResumeFacts, saveResume, confirmResume, getResumePdf } from '../api/client'
import type { ResumeView, ResumeVersion, ResumeSection } from '../api/types'
import { changedSections, sectionKinds } from '../model/templates'
const route = useRoute(), account = useAccountSession()
const view = ref<ResumeView | null>(null), draft = ref<ResumeVersion | null>(null), facts = ref<ConfirmedProfile | null>(null)
const name = ref(''), busy = ref(false), error = ref(''), notice = ref(''), initial = ref(''), pdfUrl = ref('')
const proposal = ref<CopilotResult | null>(null), selected = ref<string[]>([])
const id = computed(() => typeof route.query.id === 'string' ? route.query.id : '')
const dirty = computed(() => !!draft.value && initial.value !== JSON.stringify({ name: name.value, version: draft.value }))
const unused = computed(() => facts.value?.experiences.filter(f => f.originalText.trim() && f.originalText.length <= 6000 && !(f.module === 'SKILL' && f.mastery === 'NOT_MASTERED') && !draft.value?.snapshot.sections.some(s => s.factIds.includes(f.factId))) ?? [])
const edits = computed(() => draft.value && proposal.value?.proposal.candidate ? changedSections(draft.value.snapshot.sections, proposal.value.proposal.candidate.sections) : [])
const staleProposal = computed(() => !!proposal.value && (!draft.value || proposal.value.proposal.baseRevision !== draft.value.snapshot.revision || proposal.value.proposal.baseVersionId !== draft.value.id))
let serial = 0
function releasePdf() { if (pdfUrl.value) URL.revokeObjectURL(pdfUrl.value); pdfUrl.value = '' }
function apply(value: ResumeView) {
  view.value = value; name.value = value.name
  draft.value = JSON.parse(JSON.stringify(value.versions.find(v => v.id === value.currentVersionId))) as ResumeVersion
  initial.value = JSON.stringify({ name: name.value, version: draft.value }); proposal.value = null; selected.value = []; releasePdf()
}
async function run(action: () => Promise<void>) { busy.value = true; error.value = ''; notice.value = ''; try { await action() } catch (e) { error.value = e instanceof Error ? e.message : '操作失败，请重试。' } finally { busy.value = false } }
async function load() {
  const runId = ++serial
  if (!id.value) return
  await run(async () => {
    const value = await getResume(id.value)
    if (runId !== serial) return
    apply(value)
    if (typeof route.query.targetId === 'string' && route.query.targetId !== draft.value?.snapshot.targetId) {
      const target = await getTargetDetails(route.query.targetId)
      if (runId === serial) { chooseTarget(target); notice.value = '已带入新目标，请保存当前版本后开始 AI 优化。' }
    }
  })
  try { const value = await getResumeFacts(); if (runId === serial) facts.value = value } catch { /* Existing saved versions remain available when the profile is missing. */ }
}
async function save() {
  await run(async () => {
    if (!view.value || !draft.value) return
    apply(await saveResume(view.value.id, { baseRevision: view.value.revision, name: name.value, snapshot: draft.value.snapshot, contact: draft.value.contact, design: draft.value.design }))
    notice.value = '当前版本已保存。旧的 AI 候选和评分需重新生成。'
  })
}
function chooseTarget(value: JobTargetDetails | null) { if (!draft.value) return; draft.value.snapshot.targetId = value?.target.targetId ?? ''; draft.value.snapshot.targetRevision = value?.target.revision ?? ''; releasePdf() }
function addFact(fact: Experience) {
  if (!draft.value || draft.value.snapshot.sections.length >= 20) return
  draft.value.snapshot.sections.push({ sectionId: crypto.randomUUID(), title: fact.title, content: fact.originalText, factIds: [fact.factId], kind: fact.module, organization: fact.organization, startDate: fact.startDate, endDate: fact.endDate })
}
function move(index: number, direction: number) {
  if (!draft.value) return
  const rows = draft.value.snapshot.sections, next = index + direction
  if (next < 0 || next >= rows.length) return
  const item = rows.splice(index, 1)[0]!; rows.splice(next, 0, item)
}
async function refreshFacts() {
  await run(async () => {
    const value = await getResumeFacts(); facts.value = value
    if (!draft.value) return
    const valid = new Set(value.experiences.map(f => f.factId))
    for (const section of draft.value.snapshot.sections) section.factIds = section.factIds.filter(key => valid.has(key))
    draft.value.snapshot.profileRevision = value.revision
    notice.value = '已切换到最新经历依据。正文保持原样，请核对后保存；已移除失效的经历引用。'
  })
}
function receive(value: CopilotResult) {
  if (!draft.value || value.proposal.baseVersionId !== draft.value.id || (value.proposal.candidate && value.proposal.candidate.resumeId !== view.value?.id)) return
  proposal.value = value; selected.value = value.proposal.candidate ? changedSections(draft.value.snapshot.sections, value.proposal.candidate.sections).map(s => s.sectionId) : []
}
async function confirm() {
  await run(async () => {
    if (!view.value || !proposal.value || dirty.value || staleProposal.value) throw new Error('请先保存当前编辑，并基于最新版本生成候选。')
    const value = await confirmResume(view.value.id, view.value.revision, proposal.value.proposal.taskId, selected.value)
    apply(value); notice.value = '已采纳所选修改并创建新版本。原版本保留在历史记录中。'
  })
}
async function exportPdf(download = false) {
  await run(async () => {
    if (!view.value || !draft.value || dirty.value) throw new Error('请先保存当前编辑，再导出对应版本。')
    const blob = await getResumePdf(view.value.id, draft.value.id); releasePdf(); pdfUrl.value = URL.createObjectURL(blob)
    if (download) { const a = document.createElement('a'); a.href = pdfUrl.value; a.download = `${view.value.name.replace(/[\\/:*?"<>|]/g, '-')}.pdf`; a.click() }
  })
}
function beforeUnload(event: BeforeUnloadEvent) { if (dirty.value) { event.preventDefault(); event.returnValue = '' } }
window.addEventListener('beforeunload', beforeUnload)
onBeforeRouteLeave(() => !dirty.value || window.confirm('当前修改尚未保存，确定离开吗？'))
watch(() => route.query.id, () => { view.value = null; draft.value = null; void load() }, { immediate: true })
watch(() => route.query.targetId, value => {
  if (typeof value === 'string' && draft.value && value !== draft.value.snapshot.targetId) void run(async () => {
    chooseTarget(await getTargetDetails(value)); notice.value = '已带入新目标，请保存当前版本后开始 AI 优化。'
  })
})
watch(account.epoch, () => { serial++; view.value = null; draft.value = null; facts.value = null; proposal.value = null; name.value = ''; initial.value = ''; error.value = ''; notice.value = ''; releasePdf() })
watch(dirty, value => { if (value) releasePdf() })
onBeforeUnmount(() => { serial++; releasePdf(); window.removeEventListener('beforeunload', beforeUnload) })
function oldSection(section: ResumeSection) { return draft.value?.snapshot.sections.find(s => s.sectionId === section.sectionId) }
</script>
<template>
  <ResumeLayout><template #title>简历工作台</template><template #description>选择真实经历，调整表达和样式，为目标岗位保存专属版本。</template><template #actions><div v-if="view" class="actions"><RouterLink :to="{ path: '/resumes/versions', query: { id: view.id } }">查看版本</RouterLink><button class="primary" :disabled="busy || !dirty" @click="save">{{ busy ? '处理中…' : dirty ? '保存当前版本' : '已保存' }}</button></div></template>
    <p v-if="error" class="error" role="alert">{{ error }}</p><p v-if="notice" class="success" role="status">{{ notice }}</p>
    <section v-if="!id" class="card empty-state"><h2>先选择一份简历</h2><p class="muted">创建简历后，可编辑、优化并导出。</p><RouterLink to="/resumes">前往我的简历 →</RouterLink></section>
    <template v-if="view && draft">
      <p v-if="view.storageMode !== 'MYSQL'" class="error">当前是内存联调模式，重启会丢失简历。正式使用请启用 MySQL。</p>
      <div class="editor-grid"><div class="editor-controls">
        <section class="card"><h2>内容与目标</h2><fieldset :disabled="busy"><label>简历名称<input v-model="name" maxlength="100" required></label>
          <JobsTargetPicker :target-id="draft.snapshot.targetId" :disabled="busy" @select="chooseTarget" />
          <div class="two-fields"><label>姓名<input v-model="draft.contact.name" maxlength="100"></label><label>手机<input v-model="draft.contact.phone" maxlength="100"></label><label>邮箱<input v-model="draft.contact.email" maxlength="200"></label><label>城市<input v-model="draft.contact.city" maxlength="100"></label></div>
          <label>内容语言<select v-model="draft.snapshot.language"><option value="zh-CN">中文</option><option value="en">英文</option></select></label>
          <details><summary>从经历库补入条目（{{ unused.length }}）</summary><p class="muted">只列出已确认且尚未使用的经历。最多 20 个条目。</p><button type="button" :disabled="busy" @click="refreshFacts">刷新经历依据</button><p v-if="facts && facts.revision !== draft.snapshot.profileRevision" class="error">经历库已更新，请先刷新依据并核对正文。</p><article v-for="fact in unused" :key="fact.factId" class="fact-option"><span><strong>{{ fact.title }}</strong><span class="excerpt">{{ fact.originalText }}</span></span><button type="button" :disabled="draft.snapshot.sections.length >= 20" @click="addFact(fact)">补入</button></article><RouterLink to="/profile">补充新的真实经历 →</RouterLink></details>
          <article v-for="(section, index) in draft.snapshot.sections" :key="section.sectionId" class="experience-editor"><span class="entry-number">经历 {{ String(index + 1).padStart(2, '0') }} / {{ draft.snapshot.sections.length }}</span><div class="two-fields"><label>分类<select v-model="section.kind"><option v-for="(label, key) in sectionKinds" :key="key" :value="key">{{ label }}</option></select></label><label>标题<input v-model="section.title" maxlength="200" required></label></div><label>单位 / 项目组织<input v-model="section.organization" maxlength="200"></label><div class="two-fields"><label>开始月份<input v-model="section.startDate" type="month"></label><label>结束月份<input v-model="section.endDate" type="month"></label></div><label>经历内容<textarea v-model="section.content" rows="5" maxlength="6000" required></textarea></label><small>关联 {{ section.factIds.length }} 条已确认事实；手动编辑不回写经历库。</small><div class="actions"><button type="button" :disabled="index === 0" @click="move(index, -1)">上移</button><button type="button" :disabled="index === draft.snapshot.sections.length - 1" @click="move(index, 1)">下移</button><button type="button" class="danger" :disabled="draft.snapshot.sections.length <= 1" @click="draft.snapshot.sections.splice(index, 1)">从此简历移除</button></div></article>
        </fieldset></section>
        <section class="card"><h2>模板与排版</h2><TemplateGallery v-model="draft.design.templateId" :disabled="busy" /><fieldset :disabled="busy"><div class="two-fields"><label>主题色<input v-model="draft.design.color" type="color"></label><label>正文字号 {{ draft.design.fontSize }} pt<input v-model.number="draft.design.fontSize" type="range" min="9" max="14" step="1"></label><label>行距 {{ draft.design.lineHeight }}<input v-model.number="draft.design.lineHeight" type="range" min="1.3" max="2" step="0.1"></label><label>页边距 {{ draft.design.margin }} mm<input v-model.number="draft.design.margin" type="range" min="12" max="28" step="1"></label></div></fieldset><p class="muted">切换模板保留全部内容。右侧为内容预览；实际分页请查看保存版本的 PDF。</p></section>
      </div><section class="preview-wrap"><div class="preview-toolbar"><span>{{ dirty ? '有未保存修改' : '当前版本已保存' }} · A4 内容预览</span><div><button :disabled="busy || dirty" @click="exportPdf(false)">检查 PDF</button> <button :disabled="busy || dirty" @click="exportPdf(true)">下载 PDF</button></div></div><div class="paper-scroll"><ResumePreview :version="draft" /></div></section></div>
      <section v-if="pdfUrl" class="card" style="margin-top:22px"><div class="section-heading"><h2>已保存版本 · PDF 分页预览</h2><button @click="releasePdf">关闭</button></div><iframe :src="pdfUrl" title="已保存版本 PDF 预览" class="pdf-frame"></iframe></section>
      <section class="card" style="margin-top:22px"><h2>面向目标公司的 AI 优化</h2><p v-if="dirty" class="muted">先保存当前修改，再开启 AI 优化，确保候选对应同一版本。</p><ResumeCopilotPanel v-else :key="`${view.id}:${draft.id}:${draft.snapshot.revision}`" :resume-id="view.id" :version-id="draft.id" @proposal="receive" /></section>
      <section v-if="proposal" class="card" style="margin-top:22px"><div class="section-heading"><h2>审核修改并创建新版本</h2><button :disabled="busy" @click="proposal = null; selected = []">放弃候选</button></div><p v-if="staleProposal || dirty" class="error">当前内容已变化，请基于保存后的版本重新生成候选。</p><p v-else-if="proposal.status !== 'READY'" class="error">候选存在事实冲突，请先补充经历或澄清要求。</p><div class="candidate-list"><article v-for="section in edits" :key="section.sectionId" class="candidate-item"><label><input v-model="selected" type="checkbox" :value="section.sectionId" :disabled="busy || staleProposal || dirty"><strong>{{ oldSection(section) ? '优化表达' : '补入经历' }} · {{ section.title }}</strong></label><div class="compare"><div><small>当前内容</small><p>{{ oldSection(section)?.content || '当前简历未使用此经历' }}</p></div><div><small>候选内容</small><p>{{ section.content }}</p></div></div><small v-for="check in proposal.checks.filter(c => c.sectionId === section.sectionId)" :key="check.sectionId">依据：{{ check.reason }}<span v-for="(evidence, i) in check.evidence" :key="i"> · {{ evidence.quote }}</span></small></article></div><div class="actions"><button class="primary" :disabled="busy || dirty || staleProposal || proposal.status !== 'READY' || !selected.length" @click="confirm">{{ busy ? '校验并保存中…' : `采纳 ${selected.length} 项并保存新版本` }}</button><span class="muted">保存前会再次检查所选内容与版本。</span></div></section>
    </template>
  </ResumeLayout>
</template>
<style scoped src="../workspace.css"></style>
