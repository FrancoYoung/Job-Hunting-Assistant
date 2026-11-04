<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { onBeforeRouteLeave, useRoute, useRouter } from 'vue-router'
import { useAccountSession, useJobJourney } from '@/modules/account'
import { loadCopilotReview, type CopilotResult } from '@/modules/ai-tools'
import { JobsTargetPicker, getTargetDetails, type JobTargetDetails } from '@/modules/jobs'
import type { ConfirmedProfile, Experience } from '@/modules/profile'
import ResumeLayout from '../components/ResumeLayout.vue'
import TemplateGallery from '../components/TemplateGallery.vue'
import ResumePreview from '../components/ResumePreview.vue'
import SaveResumeDialog from '../components/SaveResumeDialog.vue'
import ResumePhotoEditor from '../components/ResumePhotoEditor.vue'
import { createResume, getResume, getResumeFacts, saveResume, confirmResume, getResumePdf } from '../api/client'
import type { ResumeView, ResumeVersion, ResumeSection } from '../api/types'
import { changedSections, sectionKinds, photoTemplate } from '../model/templates'
import { blankResumeVersion, deferredResumeCreation } from '../model/blankDraft'
import { reviewForSnapshot } from '../model/copilotReview'
const route = useRoute(), router = useRouter(), account = useAccountSession()
const journey = useJobJourney()
const view = ref<ResumeView | null>(null), draft = ref<ResumeVersion | null>(null), facts = ref<ConfirmedProfile | null>(null)
const name = ref(''), busy = ref(false), error = ref(''), notice = ref(''), initial = ref(''), pdfUrl = ref('')
const proposal = ref<CopilotResult | null>(null), selected = ref<string[]>([])
const firstSave = deferredResumeCreation(createResume)
const firstPending = firstSave.pending
const factsError = ref('')
const saveDialog = ref(false), firstFact = ref<Experience | null>(null)
const photoProcessing = ref(false)
const blank = computed(() => route.query.draft === '1' && !id.value)
const locked = computed(() => busy.value || !!firstPending.value || photoProcessing.value)
const id = computed(() => typeof route.query.id === 'string' ? route.query.id : '')
const dirty = computed(() => !!draft.value && (!!firstPending.value || initial.value !== JSON.stringify({ name: name.value, version: draft.value })))
const unused = computed(() => facts.value?.experiences.filter(f => f.confirmed && f.originalText.trim() && f.originalText.length <= 6000 && !(f.module === 'SKILL' && f.mastery === 'NOT_MASTERED') && !draft.value?.snapshot.sections.some(s => s.factIds.includes(f.factId))) ?? [])
const edits = computed(() => draft.value && proposal.value?.proposal.candidate ? changedSections(draft.value.snapshot.sections, proposal.value.proposal.candidate.sections) : [])
const staleProposal = computed(() => !!proposal.value && (!draft.value || proposal.value.proposal.baseRevision !== draft.value.snapshot.revision || proposal.value.proposal.baseVersionId !== draft.value.id))
let serial = 0
function releasePdf() { if (pdfUrl.value) URL.revokeObjectURL(pdfUrl.value); pdfUrl.value = '' }
function apply(value: ResumeView) {
  view.value = value; name.value = value.name
  draft.value = JSON.parse(JSON.stringify(value.versions.find(v => v.id === value.currentVersionId))) as ResumeVersion
  journey.resume(value.id, value.currentVersionId, draft.value.snapshot.targetId)
  initial.value = JSON.stringify({ name: name.value, version: draft.value }); proposal.value = null; selected.value = []; releasePdf()
}
async function run(action: () => Promise<void>) { busy.value = true; error.value = ''; notice.value = ''; try { await action() } catch (e) { error.value = e instanceof Error ? e.message : '操作失败，请重试。' } finally { busy.value = false } }
async function loadFacts(runId: number) {
  factsError.value = ''
  try {
    const value = await getResumeFacts()
    if (runId !== serial) return
    facts.value = value
    if (!view.value && draft.value) {
      draft.value.snapshot.profileRevision = value.revision
      if (value.basics.confirmed) {
        const { name: fullName, phone, email, city } = value.basics
        draft.value.contact = { name: fullName, phone, email, city }
      }
    }
  } catch (e) { if (runId === serial) factsError.value = e instanceof Error ? e.message : '经历库读取失败，请重试。' }
}
async function load() {
  const runId = ++serial
  if (!id.value && !blank.value) return
  await run(async () => {
    if (blank.value) {
      name.value = '我的求职简历'
      draft.value = blankResumeVersion(typeof route.query.template === 'string' ? route.query.template : '')
      await loadFacts(runId)
      if (runId !== serial) return
    } else {
      const value = await getResume(id.value)
      if (runId !== serial) return
      apply(value)
      await loadFacts(runId)
      if (runId !== serial) return
    }
    if (typeof route.query.targetId === 'string' && route.query.targetId !== draft.value?.snapshot.targetId) {
      try {
        const target = await getTargetDetails(route.query.targetId)
        if (runId === serial) { chooseTarget(target); notice.value = '已带入目标岗位。' }
      } catch (e) { if (runId === serial) error.value = e instanceof Error ? e.message : '目标岗位读取失败，请重新选择。' }
    }
    if (runId === serial && !view.value) initial.value = JSON.stringify({ name: name.value, version: draft.value })
    if (runId === serial && view.value) await restoreReview(runId)
  })
}
function openSave(fact?: Experience) {
  if (locked.value || !draft.value) return
  if (!view.value && !fact) { notice.value = '请先补入一条已确认经历，再保存简历。'; return }
  firstFact.value = fact ?? null
  error.value = ''; saveDialog.value = true
}
function cancelSave() { if (!busy.value) { saveDialog.value = false; firstFact.value = null; error.value = '' } }
async function save(nextName: string) {
  if (busy.value || !draft.value) return
  name.value = nextName
  if (!view.value && firstFact.value) {
    const version = draft.value
    await persistFirst({ name: nextName, language: version.snapshot.language, targetId: version.snapshot.targetId,
      design: version.design, contact: version.contact, factIds: [firstFact.value.factId] })
    return
  }
  await run(async () => {
    if (!view.value || !draft.value) return
    apply(await saveResume(view.value.id, { baseRevision: view.value.revision, name: name.value, snapshot: draft.value.snapshot, contact: draft.value.contact, design: draft.value.design }))
    saveDialog.value = false; firstFact.value = null
    notice.value = '当前版本已保存。旧的 AI 候选和评分需重新生成。'
  })
}
function chooseTarget(value: JobTargetDetails | null) { if (!draft.value) return; draft.value.snapshot.targetId = value?.target.targetId ?? ''; draft.value.snapshot.targetRevision = value?.target.revision ?? ''; if (value) journey.target(value.target.targetId); releasePdf() }
async function addFact(fact: Experience) {
  if (!draft.value || busy.value || firstPending.value || draft.value.snapshot.sections.length >= 20) return
  if (!view.value) {
    openSave(fact)
    return
  }
  draft.value.snapshot.sections.push({ sectionId: crypto.randomUUID(), title: fact.title, content: fact.originalText, factIds: [fact.factId], kind: fact.module, organization: fact.organization, startDate: fact.startDate, endDate: fact.endDate })
}
async function persistFirst(body?: Parameters<typeof firstSave.submit>[0]) {
  if (busy.value) return
  const runId = serial
  await run(async () => {
    const value = await firstSave.submit(body)
    if (!value || runId !== serial) return
    apply(value); saveDialog.value = false; firstFact.value = null
    await router.replace({ path: '/resumes/editor', query: { id: value.id } })
    notice.value = '已补入首条经历并保存到账号。后续修改请点击预览右上角“保存”。'
  })
}
function move(index: number, direction: number) {
  if (!draft.value) return
  const rows = draft.value.snapshot.sections, next = index + direction
  if (next < 0 || next >= rows.length) return
  const item = rows.splice(index, 1)[0]!; rows.splice(next, 0, item)
}
async function refreshFacts() {
  if (locked.value) return
  const runId = serial
  await run(async () => {
    const value = await getResumeFacts()
    if (runId !== serial || !draft.value) return
    facts.value = value; factsError.value = ''
    const valid = new Set(value.experiences.map(f => f.factId))
    for (const section of draft.value.snapshot.sections) section.factIds = section.factIds.filter(key => valid.has(key))
    draft.value.snapshot.profileRevision = value.revision
    notice.value = view.value ? '已切换到最新经历依据。正文保持原样，请核对后保存。' : '已更新可补入的经历；空白草稿尚未保存。'
  })
}
function receive(value: CopilotResult) {
  if (!draft.value || value.proposal.baseVersionId !== draft.value.id || (value.proposal.candidate && value.proposal.candidate.resumeId !== view.value?.id)) return
  proposal.value = value; selected.value = value.proposal.candidate ? changedSections(draft.value.snapshot.sections, value.proposal.candidate.sections).map(s => s.sectionId) : []
}
async function restoreReview(runId: number) {
  const conversationId = route.query.conversationId
  if (typeof conversationId !== 'string' || !draft.value || !view.value) return
  const conversation = await loadCopilotReview(conversationId)
  if (runId !== serial || !draft.value) return
  receive(reviewForSnapshot(conversation, draft.value.snapshot))
  await nextTick(() => document.getElementById('candidate-review')?.scrollIntoView({ behavior: 'smooth', block: 'start' }))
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
    if (download) { const a = document.createElement('a'); a.href = pdfUrl.value; a.download = `${view.value.name.replace(/[\\/:*?"<>|]/g, '-')}.pdf`; a.click(); journey.exported(view.value.id, draft.value.id, draft.value.snapshot.targetId) }
  })
}
function beforeUnload(event: BeforeUnloadEvent) { if (dirty.value || photoProcessing.value) { event.preventDefault(); event.returnValue = '' } }
window.addEventListener('beforeunload', beforeUnload)
onBeforeRouteLeave(() => !firstSave.saving.value && ((!dirty.value && !photoProcessing.value) || window.confirm('当前草稿或修改尚未确认保存，确定离开吗？')))
watch(() => [route.query.id, route.query.draft, route.query.template], () => {
  if (id.value && view.value?.id === id.value) return
  firstSave.reset(); saveDialog.value = false; firstFact.value = null; view.value = null; draft.value = null; facts.value = null; proposal.value = null; selected.value = []; factsError.value = ''; initial.value = ''; void load()
}, { immediate: true })
watch(() => route.query.targetId, value => {
  if (typeof value === 'string' && draft.value && !locked.value && value !== draft.value.snapshot.targetId) {
    const runId = serial
    void run(async () => { const target = await getTargetDetails(value); if (runId === serial) { chooseTarget(target); notice.value = '已带入新目标。' } })
  }
})
watch(account.epoch, () => { serial++; firstSave.reset(); saveDialog.value = false; firstFact.value = null; factsError.value = ''; view.value = null; draft.value = null; facts.value = null; proposal.value = null; name.value = ''; initial.value = ''; error.value = ''; notice.value = ''; releasePdf() })
watch(dirty, value => { if (value) releasePdf() })
watch(() => route.query.conversationId, () => { proposal.value = null; selected.value = []; if (view.value && !dirty.value) void run(() => restoreReview(serial)) })
onBeforeUnmount(() => { serial++; firstSave.reset(); releasePdf(); window.removeEventListener('beforeunload', beforeUnload) })
function oldSection(section: ResumeSection) { return draft.value?.snapshot.sections.find(s => s.sectionId === section.sectionId) }
</script>
<template>
  <ResumeLayout><template #title>简历工作台</template><template #description>选择真实经历，调整表达和样式，为目标岗位保存专属版本。</template><template #actions><div v-if="view" class="actions"><RouterLink :to="{ path: '/resumes/versions', query: { id: view.id } }">查看版本</RouterLink></div></template>
    <p v-if="error" class="error" role="alert">{{ error }}</p><p v-if="notice" class="success" role="status">{{ notice }}</p>
    <section v-if="!id && !blank" class="card empty-state"><h2>先选择一份简历</h2><p class="muted">创建简历后，可编辑、优化并导出。</p><RouterLink to="/resumes">前往我的简历 →</RouterLink></section>
    <template v-if="draft">
      <section class="ai-entry card" aria-labelledby="ai-entry-title"><div><span class="eyebrow">下一步 · 优化表达</span><h2 id="ai-entry-title">针对心仪岗位，打磨这份简历</h2><p class="muted">在独立 AI 页面分析岗位要求、讨论修改，再回这里审核并保存。</p></div><div><RouterLink v-if="view && !dirty && !busy" class="primary" :to="{ path: '/ai-tools', query: { resumeId: view.id, versionId: draft.id } }">打开 AI 优化 →</RouterLink><button v-else class="primary" disabled>打开 AI 优化 →</button><p v-if="dirty || !view" class="muted">请先保存简历</p></div></section>
      <section v-if="!view" class="card draft-hint" aria-label="未保存草稿"><strong>未保存草稿</strong><p>模板已就绪。请在下方补入已确认经历，首次补入时填写名称并确认保存到账号。仅修改联系方式或排版不会创建简历。</p><p v-if="firstPending" role="status">首次保存结果尚未确认，请重试同一次保存。核对完成前暂不能继续编辑。</p><button v-if="firstPending" class="primary" :disabled="busy" @click="persistFirst()">{{ busy ? '保存中…' : '重试首次保存' }}</button></section>
      <p v-if="view && view.storageMode !== 'MYSQL'" class="error">当前是内存联调模式，重启会丢失简历。正式使用请启用 MySQL。</p>
      <div class="editor-grid"><div class="editor-controls">
        <section class="card"><h2>{{ view ? '内容与目标' : '从真实经历开始' }}</h2><fieldset :disabled="busy || !!firstPending">

          <JobsTargetPicker :target-id="draft.snapshot.targetId" :disabled="locked" @select="chooseTarget" />
          <div class="two-fields"><label>姓名<input v-model="draft.contact.name" maxlength="100"></label><label>手机<input v-model="draft.contact.phone" maxlength="100"></label><label>邮箱<input v-model="draft.contact.email" maxlength="200"></label><label>城市<input v-model="draft.contact.city" maxlength="100"></label></div>
          <label>内容语言<select v-model="draft.snapshot.language"><option value="zh-CN">中文</option><option value="en">英文</option></select></label><p class="muted">补入经历使用已确认原文。选择英文不会自动翻译，可在保存后通过 AI 优化生成并核对英文表达。</p>

          <ResumePhotoEditor v-if="photoTemplate(draft.design.templateId)" v-model="draft.design.photo" :disabled="busy || !!firstPending" @processing="photoProcessing = $event" />

          <details :open="!view"><summary>从经历库补入条目（{{ unused.length }}）</summary><p class="muted">只列出已确认且尚未使用的经历。最多 20 个条目；补入后可编辑、排序和移除。</p><p v-if="factsError" class="error" role="alert">{{ factsError }}</p><p v-else-if="!busy && !unused.length" class="muted">暂无可补入条目，请先到经历库添加或确认经历。</p><button type="button" :disabled="locked" @click="refreshFacts">刷新经历依据</button><p v-if="facts && facts.revision !== draft.snapshot.profileRevision" class="error">经历库已更新，请先刷新依据并核对正文。</p><article v-for="fact in unused" :key="fact.factId" class="fact-option"><span><strong>{{ fact.title }}</strong><span class="excerpt">{{ fact.originalText }}</span></span><button type="button" :disabled="locked || draft.snapshot.sections.length >= 20" @click="addFact(fact)">{{ !view ? '补入并保存' : '补入' }}</button></article><RouterLink :to="{ path: '/profile', query: draft.snapshot.targetId ? { targetId: draft.snapshot.targetId } : {} }">补充新的真实经历 →</RouterLink></details>
          <article v-for="(section, index) in draft.snapshot.sections" :key="section.sectionId" class="experience-editor"><span class="entry-number">经历 {{ String(index + 1).padStart(2, '0') }} / {{ draft.snapshot.sections.length }}</span><div class="two-fields"><label>分类<select v-model="section.kind"><option v-for="(label, key) in sectionKinds" :key="key" :value="key">{{ label }}</option></select></label><label>标题<input v-model="section.title" maxlength="200" required></label></div><label>单位 / 项目组织<input v-model="section.organization" maxlength="200"></label><div class="two-fields"><label>开始月份<input v-model="section.startDate" type="month"></label><label>结束月份<input v-model="section.endDate" type="month"></label></div><label>经历内容<textarea v-model="section.content" rows="5" maxlength="6000" required></textarea></label><small>关联 {{ section.factIds.length }} 条已确认事实；手动编辑不回写经历库。</small><div class="actions"><button type="button" :disabled="index === 0" @click="move(index, -1)">上移</button><button type="button" :disabled="index === draft.snapshot.sections.length - 1" @click="move(index, 1)">下移</button><button type="button" class="danger" :disabled="draft.snapshot.sections.length <= 1" @click="draft.snapshot.sections.splice(index, 1)">从此简历移除</button></div></article>
        </fieldset></section>
        <section class="card"><h2>模板与排版</h2><TemplateGallery v-model="draft.design.templateId" :disabled="locked" /><fieldset :disabled="locked"><div class="two-fields"><label>主题色<input v-model="draft.design.color" type="color"></label><label>正文字号 {{ draft.design.fontSize }} pt<input v-model.number="draft.design.fontSize" type="range" min="9" max="14" step="1"></label><label>行距 {{ draft.design.lineHeight }}<input v-model.number="draft.design.lineHeight" type="range" min="1.3" max="2" step="0.1"></label><label>页边距 {{ draft.design.margin }} mm<input v-model.number="draft.design.margin" type="range" min="12" max="28" step="1"></label></div></fieldset><p class="muted">切换模板保留全部内容。右侧为内容预览；实际分页请查看保存版本的 PDF。</p></section>
      </div><section class="preview-wrap"><div class="preview-toolbar"><span>{{ !view ? '未保存草稿' : dirty ? '有未保存修改' : '当前版本已保存' }} · A4 内容预览</span><div class="preview-actions"><button class="primary" :disabled="locked" @click="openSave()">保存</button><button :disabled="!view || locked || dirty" @click="exportPdf(false)">检查 PDF</button> <button :disabled="!view || locked || dirty" @click="exportPdf(true)">下载 PDF</button></div></div><div class="paper-scroll"><ResumePreview :version="draft" /></div></section></div>
      <section v-if="pdfUrl" class="card" style="margin-top:22px"><div class="section-heading"><h2>已保存版本 · PDF 分页预览</h2><button @click="releasePdf">关闭</button></div><iframe :src="pdfUrl" title="已保存版本 PDF 预览" class="pdf-frame"></iframe></section>

      <section v-if="proposal" id="candidate-review" class="card" style="margin-top:22px"><div class="section-heading"><h2>审核修改并创建新版本</h2><button :disabled="busy" @click="proposal = null; selected = []">放弃候选</button></div><p v-if="staleProposal || dirty" class="error">当前内容已变化，请基于保存后的版本重新生成候选。</p><p v-else-if="proposal.status !== 'READY'" class="error">候选存在事实冲突，请先补充经历或澄清要求。</p><div class="candidate-list"><article v-for="section in edits" :key="section.sectionId" class="candidate-item"><label><input v-model="selected" type="checkbox" :value="section.sectionId" :disabled="busy || staleProposal || dirty"><strong>{{ oldSection(section) ? '优化表达' : '补入经历' }} · {{ section.title }}</strong></label><div class="compare"><div><small>当前内容</small><p>{{ oldSection(section)?.content || '当前简历未使用此经历' }}</p></div><div><small>候选内容</small><p>{{ section.content }}</p></div></div><small v-for="check in proposal.checks.filter(c => c.sectionId === section.sectionId)" :key="check.sectionId">依据：{{ check.reason }}<span v-for="(evidence, i) in check.evidence" :key="i"> · {{ evidence.quote }}</span></small></article></div><div class="actions"><button class="primary" :disabled="busy || dirty || staleProposal || proposal.status !== 'READY' || !selected.length" @click="confirm">{{ busy ? '校验并保存中…' : `采纳 ${selected.length} 项并保存新版本` }}</button><span class="muted">保存前会再次检查所选内容与版本。</span></div></section>
    </template>
    <SaveResumeDialog v-if="saveDialog" :initial-name="name" :busy="busy" :name-locked="!!firstPending" :error="error" @confirm="save" @cancel="cancelSave" />
  </ResumeLayout>
</template>
<style scoped src="../workspace.css"></style>
<style scoped>.ai-entry{display:flex;align-items:center;justify-content:space-between;gap:22px;margin-bottom:22px;background:#f0f6ed}.ai-entry h2{margin:8px 0}.ai-entry>div:last-child{flex-shrink:0;text-align:center}.ai-entry a{display:inline-block;text-decoration:none}.ai-entry>div:last-child p{margin:8px 0 0;font-size:11px}@media(max-width:650px){.ai-entry{align-items:flex-start;flex-direction:column}}</style>

<style scoped>
.draft-hint{margin-bottom:22px;background:#edf6f0;border-color:#c9dfd0}.draft-hint p{margin:8px 0 0;font-size:14px;line-height:1.7}.draft-hint button{margin-top:12px}
.preview-toolbar{flex-wrap:wrap}.preview-actions{display:flex;justify-content:flex-end;gap:6px;flex-wrap:wrap;margin-left:auto}
.fact-option>span{flex:1}.fact-option>button{flex-shrink:0;white-space:nowrap}.fact-option{margin-top:12px}
</style>
