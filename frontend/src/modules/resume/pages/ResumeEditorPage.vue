<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { onBeforeRouteLeave, useRoute, useRouter } from 'vue-router'
import { useAccountSession, useJobJourney } from '@/modules/account'
import { loadCopilotReview, type CopilotResult } from '@/modules/ai-tools'
import { JobsTargetPicker, getTargetDetails, type JobTargetDetails } from '@/modules/jobs'
import { usableExperience, type Experience } from '@/modules/profile'
import ResumeLayout from '../components/ResumeLayout.vue'
import TemplateGallery from '../components/TemplateGallery.vue'
import ResumePreview from '../components/ResumePreview.vue'
import SaveResumeDialog from '../components/SaveResumeDialog.vue'
import ResumePhotoEditor from '../components/ResumePhotoEditor.vue'
import { createResume, getResume, getResumeFacts, saveResume, confirmResume, getResumePdfFile, type ResumeFacts } from '../api/client'
import { sectionBody } from '../model/materials'
import { pdfSummary, startPdfDownload } from '../model/pdf'
import type { ResumeView, ResumeVersion, ResumeSection } from '../api/types'
import { changedSections, sectionKinds, photoTemplate } from '../model/templates'
import { blankResumeVersion, deferredResumeCreation } from '../model/blankDraft'
import { reviewForSnapshot } from '../model/copilotReview'
import { resumeContent, saveWithRecovery } from '../model/saveRecovery'
const route = useRoute(), router = useRouter(), account = useAccountSession()
const journey = useJobJourney()
const view = ref<ResumeView | null>(null), draft = ref<ResumeVersion | null>(null), facts = ref<ResumeFacts | null>(null)
const name = ref(''), busy = ref(false), error = ref(''), notice = ref(''), initial = ref(''), pdfUrl = ref('')
const pdfInfo = ref(''), stalePdf = ref(false)
const pdfPanel = ref<HTMLElement | null>(null), pdfPreviewButton = ref<HTMLButtonElement | null>(null)
const proposal = ref<CopilotResult | null>(null), selected = ref<string[]>([])
const firstSave = deferredResumeCreation(createResume)
const firstPending = firstSave.pending
const factsError = ref('')
const saveDialog = ref(false), firstFact = ref<Experience | null>(null)
const removedSection = ref<{ section: ResumeSection; index: number; versionId: string } | null>(null)
const photoProcessing = ref(false), saving = ref(false), saveError = ref('')
let saveTimer: ReturnType<typeof setTimeout> | undefined, saveTask: Promise<boolean> | null = null
const blank = computed(() => route.query.draft === '1' && !id.value)
const locked = computed(() => busy.value || saving.value || !!firstPending.value || photoProcessing.value)
const id = computed(() => typeof route.query.id === 'string' ? route.query.id : typeof route.query.resumeId === 'string' ? route.query.resumeId : '')
const dirty = computed(() => !!draft.value && (!!firstPending.value || initial.value !== JSON.stringify({ name: name.value, version: draft.value })))
const editorPanels = computed(() => view.value ? ['settings', 'experiences'] : ['experiences', 'settings'])
const unused = computed(() => facts.value?.experiences.filter(f => usableExperience(f) && !draft.value?.snapshot.sections.some(s => s.factIds.includes(f.factId))) ?? [])
const factsChanged = computed(() => !!view.value && !!facts.value && facts.value.revision !== draft.value?.snapshot.profileRevision)
const edits = computed(() => draft.value && proposal.value?.proposal.candidate ? changedSections(draft.value.snapshot.sections, proposal.value.proposal.candidate.sections) : [])
const staleProposal = computed(() => !!proposal.value && (!draft.value || proposal.value.proposal.baseRevision !== draft.value.snapshot.revision || proposal.value.proposal.baseVersionId !== draft.value.id))
let serial = 0
let scrollBeforePdf: number | null = null
function releasePdf() { if (pdfUrl.value) URL.revokeObjectURL(pdfUrl.value); pdfUrl.value = ''; pdfInfo.value = ''; scrollBeforePdf = null }
async function closePdfPreview() {
  const previousScroll = scrollBeforePdf
  releasePdf()
  await nextTick()
  if (previousScroll !== null) window.scrollTo({ top: previousScroll, behavior: 'instant' })
  pdfPreviewButton.value?.focus()
}
function apply(value: ResumeView) {
  view.value = value; name.value = value.name
  draft.value = JSON.parse(JSON.stringify(value.versions.find(v => v.id === value.currentVersionId))) as ResumeVersion
  journey.resume(value.id, value.currentVersionId, draft.value.snapshot.targetId, draft.value.snapshot.revision)
  initial.value = JSON.stringify({ name: name.value, version: draft.value }); proposal.value = null; selected.value = []; releasePdf()
}
async function run(action: () => Promise<void>) {
  const ticket = serial
  busy.value = true; error.value = ''; notice.value = ''; stalePdf.value = false
  try { await action() }
  catch (e) {
    if (ticket !== serial) return
    stalePdf.value = (e as { code?: string })?.code === 'RESUME_PDF_STALE'
    if (stalePdf.value) releasePdf()
    error.value = e instanceof Error ? e.message : '操作失败，请重试。'
  } finally { if (ticket === serial) busy.value = false }
}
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
  if (view.value) { void persistEdits(); return }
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
      expectedProfileRevision: version.snapshot.profileRevision, expectedTargetRevision: version.snapshot.targetRevision,
      design: version.design, contact: version.contact, factIds: [firstFact.value.factId] })
    return
  }
  if (await persistEdits()) { saveDialog.value = false; firstFact.value = null }

}
async function persistEdits(): Promise<boolean> {
  clearTimeout(saveTimer)
  while (saveTask) { if (!await saveTask) return false }
  if (!view.value || !draft.value || photoProcessing.value) return false
  if (!dirty.value) return true
  if (factsChanged.value) { saveError.value = '经历库已更新。请点击“使用最新经历依据”，核对正文后会自动保存。'; return false }
  const ticket = serial, resumeId = view.value.id
  const body = JSON.parse(JSON.stringify({ baseRevision: view.value.revision, name: name.value, snapshot: draft.value.snapshot, contact: draft.value.contact, design: draft.value.design })) as Parameters<typeof saveResume>[1]
  const submitted = resumeContent(body.name, body)
  saving.value = true; saveError.value = ''
  const task = (async () => {
    try {
      if (!body.name.trim()) throw new Error('请填写简历名称。')
      if (body.snapshot.sections.some(row => !row.title.trim() || !row.content.trim())) throw new Error('请补齐经历标题与内容，再保存。')
      const value = await saveWithRecovery(resumeId, body, saveResume, getResume)
      if (ticket !== serial || view.value?.id !== resumeId || !draft.value) return false
      const version = value.versions.find(v => v.id === value.currentVersionId)!
      if (resumeContent(name.value, draft.value) === submitted) apply(value)
      else {
        // Keep text typed during the request; advance only the authoritative save baseline.
        view.value = value; draft.value.snapshot.revision = version.snapshot.revision
        journey.resume(value.id, version.id, version.snapshot.targetId, version.snapshot.revision)
        initial.value = JSON.stringify({ name: value.name, version })
        proposal.value = null; selected.value = []; releasePdf()
      }
      return true
    } catch (e) {
      if (ticket === serial) saveError.value = `${e instanceof Error ? e.message : '保存失败。'} 修改仍在此页，请重试；若经历库已更新，请刷新经历依据。`
      return false
    }
  })()
  saveTask = task
  try { return await task }
  finally { if (saveTask === task) saveTask = null; if (ticket === serial) saving.value = false }
}
async function openAi() {
  if (busy.value || !await persistEdits() || !view.value || !draft.value || dirty.value) return
  await router.push({
    path: '/ai-tools',
    query: {
      resumeId: view.value.id,
      versionId: draft.value.id,
      ...(draft.value.snapshot.targetId ? { targetId: draft.value.snapshot.targetId } : {}),
    },
  })
}
function fitOnePage() {
  if (!draft.value) return
  const design = draft.value.design
  design.fontSize = Math.min(design.fontSize, 10)
  design.lineHeight = Math.min(design.lineHeight, 1.4)
  design.margin = Math.min(design.margin, 14)
  notice.value = '已使用紧凑排版，请预览 PDF 核对实际页数。'
}
function scheduleSave() {
  clearTimeout(saveTimer)
  if (view.value && dirty.value && !factsChanged.value && !busy.value && !saving.value && !photoProcessing.value && !saveError.value)
    saveTimer = setTimeout(() => { void persistEdits() }, 1000)
}
watch(() => [name.value, JSON.stringify(draft.value), busy.value, saving.value, photoProcessing.value], scheduleSave)
function chooseTarget(value: JobTargetDetails | null) { if (!draft.value) return; draft.value.snapshot.targetId = value?.target.targetId ?? ''; draft.value.snapshot.targetRevision = value?.target.revision ?? ''; if (value) journey.target(value.target.targetId); releasePdf() }
async function addFact(fact: Experience) {
  if (!draft.value || busy.value || firstPending.value || draft.value.snapshot.sections.length >= 20) return
  if (!view.value) {
    openSave(fact)
    return
  }
  draft.value.snapshot.sections.push({ sectionId: crypto.randomUUID(), title: fact.title, content: sectionBody(facts.value, fact), factIds: [fact.factId], kind: fact.module, organization: fact.organization, startDate: fact.startDate, endDate: fact.endDate })
}
async function persistFirst(body?: Parameters<typeof firstSave.submit>[0]) {
  if (busy.value) return
  const runId = serial
  await run(async () => {
    const value = await firstSave.submit(body)
    if (!value || runId !== serial) return
    apply(value); saveDialog.value = false; firstFact.value = null
    await router.replace({ path: '/resumes/editor', query: { id: value.id } })
    notice.value = '简历已创建并保存。后续编辑会自动保存，可直接进入 AI 优化或下载 PDF。'
  })
}
function removeSection(index: number) {
  if (!draft.value || locked.value || draft.value.snapshot.sections.length <= 1) return
  removedSection.value = { section: JSON.parse(JSON.stringify(draft.value.snapshot.sections[index])), index, versionId: draft.value.id }
  draft.value.snapshot.sections.splice(index, 1)
}
function undoRemove() {
  const undo = removedSection.value
  if (!undo || !draft.value || locked.value || draft.value.id !== undo.versionId || draft.value.snapshot.sections.length >= 20) return
  if (!draft.value.snapshot.sections.some(row => row.sectionId === undo.section.sectionId)) draft.value.snapshot.sections.splice(undo.index, 0, undo.section)
  removedSection.value = null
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
    draft.value.snapshot.profileRevision = value.revision; saveError.value = ''
    notice.value = view.value ? '已切换到最新经历依据，正文保持原样。修改将自动保存，请核对内容。' : '已更新可补入的经历；空白草稿尚未保存。'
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
  const ticket = serial
  if (busy.value || !await persistEdits() || ticket !== serial || busy.value || dirty.value) return
  await run(async () => {
    if (!view.value || !draft.value || dirty.value) throw new Error('请先保存当前编辑，再导出对应版本。')
    const { id, name } = view.value, { versionId, revision, targetId } = draft.value.snapshot
    const pdf = await getResumePdfFile(id, versionId, revision, true)
    if (ticket !== serial || dirty.value || draft.value?.snapshot.revision !== revision || view.value?.id !== id) return
    if (download) {
      startPdfDownload(pdf, name)
      journey.exported(id, versionId, targetId, pdf.revision)
      notice.value = '已发起 PDF 下载。' + pdfSummary(pdf)
      return
    }
    releasePdf()
    pdfInfo.value = pdfSummary(pdf)
    pdfUrl.value = URL.createObjectURL(pdf.blob)
    scrollBeforePdf = window.scrollY
    await nextTick()
    pdfPanel.value?.focus({ preventScroll: true })
    pdfPanel.value?.scrollIntoView({ block: 'start', behavior: 'instant' })
  })
}
function beforeUnload(event: BeforeUnloadEvent) { if (dirty.value || photoProcessing.value) { event.preventDefault(); event.returnValue = '' } }
window.addEventListener('beforeunload', beforeUnload)
onBeforeRouteLeave(async () => {
  if (firstSave.saving.value || busy.value) return false
  if (view.value && !photoProcessing.value && (dirty.value || saving.value) && await persistEdits() && !dirty.value) return true
  return (!dirty.value && !photoProcessing.value) || window.confirm('修改尚未保存到账号，确定离开吗？可留在此页重试。')
})
watch(() => [route.query.id, route.query.draft, route.query.template], () => {
  if (id.value && view.value?.id === id.value) return
  releasePdf(); removedSection.value = null; clearTimeout(saveTimer); saveError.value = ''; saving.value = false; saveTask = null; firstSave.reset(); saveDialog.value = false; firstFact.value = null; view.value = null; draft.value = null; facts.value = null; proposal.value = null; selected.value = []; factsError.value = ''; initial.value = ''; void load()
}, { immediate: true })
watch(() => route.query.targetId, value => {
  if (typeof value === 'string' && draft.value && !locked.value && value !== draft.value.snapshot.targetId) {
    const runId = serial
    void run(async () => { const target = await getTargetDetails(value); if (runId === serial) { chooseTarget(target); notice.value = '已带入新目标。' } })
  }
})
watch(account.epoch, () => { busy.value = false; stalePdf.value = false; removedSection.value = null; clearTimeout(saveTimer); saveError.value = ''; saving.value = false; saveTask = null; serial++; firstSave.reset(); saveDialog.value = false; firstFact.value = null; factsError.value = ''; view.value = null; draft.value = null; facts.value = null; proposal.value = null; name.value = ''; initial.value = ''; error.value = ''; notice.value = ''; releasePdf() })
watch(dirty, value => { if (value) releasePdf() })
watch(() => route.query.conversationId, () => { proposal.value = null; selected.value = []; if (view.value && !dirty.value) void run(() => restoreReview(serial)) })
onBeforeUnmount(() => { clearTimeout(saveTimer); serial++; firstSave.reset(); releasePdf(); window.removeEventListener('beforeunload', beforeUnload) })
function oldSection(section: ResumeSection) { return draft.value?.snapshot.sections.find(s => s.sectionId === section.sectionId) }
</script>
<template>
  <ResumeLayout class="resume-editor-studio">
    <template #title>简历工作台</template>
    <template #actions>
      <RouterLink v-if="view" class="version-link" :to="{ path: '/resumes/versions', query: { id: view.id } }">查看版本 <span aria-hidden="true">→</span></RouterLink>
    </template>

    <p v-if="error" class="error" role="alert">
      {{ error }} <button v-if="stalePdf && !dirty" :disabled="locked" @click="load">读取最新版本</button>
    </p>
    <p v-if="notice" class="success" role="status">{{ notice }}</p>
    <section v-if="!id && !blank" class="card empty-state">
      <h2>先选择一份简历</h2><p class="muted">创建或打开一份简历，即可开始编辑。</p>
      <RouterLink to="/resumes">前往我的简历 →</RouterLink>
    </section>
    <p v-else-if="busy && !draft" class="card loading-state" role="status">正在读取简历…</p>

    <template v-if="draft">
      <section v-if="view" class="card workspace-toolbar" aria-label="简历操作栏">
        <div class="document-identity">
          <span class="document-icon" aria-hidden="true"></span>
          <div class="document-meta">
            <strong :title="name">{{ name }}</strong>
            <span class="save-status" :class="{ pending: dirty || saving, failed: saveError }" role="status" aria-live="polite">{{ saving ? '正在保存到账号…' : saveError ? '保存未完成，请重试' : dirty ? '修改将自动保存…' : '已保存到账号' }}</span>
          </div>
        </div>
        <div class="toolbar-actions">
          <button class="primary" :disabled="busy || photoProcessing" @click="persistEdits">{{ saveError ? '重试保存' : '立即保存' }}</button>
          <button :disabled="busy || photoProcessing" @click="openAi">AI 优化 →</button>
          <div class="pdf-actions">
            <button ref="pdfPreviewButton" :disabled="busy || photoProcessing" @click="exportPdf(false)">预览 PDF</button>
            <button :disabled="busy || photoProcessing" @click="exportPdf(true)">下载 PDF</button>
          </div>
        </div>
      </section>

      <p v-if="factsChanged" class="basis-update" role="status">
        经历库有更新。可下载当前版本，或使用最新经历依据继续编辑和 AI 优化。
        <button :disabled="locked" @click="refreshFacts">使用最新经历依据</button>
      </p>
      <p v-if="removedSection && removedSection.versionId === draft.id" class="basis-update" role="status">
        已从本简历移除“{{ removedSection.section.title }}”。经历库保留原始事实。
        <button :disabled="locked || draft.snapshot.sections.length >= 20" @click="undoRemove">撤销移除</button>
      </p>
      <p v-if="saveError" class="error" role="alert">
        {{ saveError }} <button v-if="!factsChanged" :disabled="locked" @click="refreshFacts">重新读取经历依据</button>
      </p>

      <section v-if="!view" class="card draft-hint" aria-label="未保存草稿">
        <strong>未保存草稿</strong>
        <p>补入第一条已确认经历后，为简历命名并保存到账号。联系方式和排版可在保存前调整。</p>
        <p v-if="firstPending" role="status">首次保存结果尚未确认，请重试同一次保存。核对完成前暂不能继续编辑。</p>
        <button v-if="firstPending" class="primary" :disabled="busy" @click="persistFirst()">{{ busy ? '保存中…' : '重试首次保存' }}</button>
      </section>
      <p v-if="view && view.storageMode !== 'MYSQL'" class="error">当前为临时演示模式，服务重启后简历不会保留。</p>

      <div class="editor-grid" :class="{ 'draft-grid': !view }">
        <div class="editor-controls">
          <template v-for="panel in editorPanels" :key="panel">
            <section v-if="panel === 'settings'" class="card">
              <h2>内容与目标</h2>
              <fieldset :disabled="busy || !!firstPending">
                <label v-if="view">简历名称<input v-model="name" maxlength="100" placeholder="给这份简历起个容易找到的名字"></label>
                <JobsTargetPicker class="editor-target" :target-id="draft.snapshot.targetId" :disabled="locked" @select="chooseTarget" />
                <h3>联系方式</h3>
                <div class="two-fields">
                  <label>姓名<input v-model="draft.contact.name" maxlength="100"></label>
                  <label>手机<input v-model="draft.contact.phone" maxlength="100"></label>
                  <label>邮箱<input v-model="draft.contact.email" maxlength="200"></label>
                  <label>城市<input v-model="draft.contact.city" maxlength="100"></label>
                </div>
                <label>内容语言<select v-model="draft.snapshot.language"><option value="zh-CN">中文</option><option value="en">英文</option></select></label>
                <p class="muted">补入经历使用已确认原文。需要英文表达时，可在保存后通过 AI 优化生成并核对。</p>
                <ResumePhotoEditor v-if="photoTemplate(draft.design.templateId)" v-model="draft.design.photo" :disabled="busy || !!firstPending" @processing="photoProcessing = $event" />
              </fieldset>
            </section>

            <section v-else class="card">
              <h2>{{ view ? '经历条目' : '从真实经历开始' }}</h2>
              <fieldset :disabled="busy || !!firstPending">
                <details class="fact-picker" :open="!view">
                  <summary>从经历库补入条目（{{ unused.length }}）</summary>
                  <p class="muted">可补入已确认且尚未使用的经历，每份简历最多 20 个条目。</p>
                  <p v-if="factsError" class="error" role="alert">{{ factsError }}</p>
                  <p v-else-if="!busy && !unused.length" class="muted">暂无可补入条目，请先到经历库添加或确认经历。</p>
                  <button type="button" :disabled="locked" @click="refreshFacts">刷新经历依据</button>
                  <p v-if="facts && facts.revision !== draft.snapshot.profileRevision" class="error">经历库已更新，请先刷新依据并核对正文。</p>
                  <article v-for="fact in unused" :key="fact.factId" class="fact-option">
                    <div><strong>{{ fact.title }}</strong><span class="excerpt">{{ sectionBody(facts, fact) }}</span></div>
                    <button type="button" :disabled="locked || draft.snapshot.sections.length >= 20" @click="addFact(fact)">{{ !view ? '补入并保存' : '补入' }}</button>
                  </article>
                  <RouterLink :to="{ path: '/profile', query: draft.snapshot.targetId ? { targetId: draft.snapshot.targetId } : {} }">补充新的真实经历 →</RouterLink>
                </details>

                <article v-for="(section, index) in draft.snapshot.sections" :key="section.sectionId" class="experience-editor">
                  <h3>经历 {{ index + 1 }} <small>/ {{ draft.snapshot.sections.length }}</small></h3>
                  <div class="two-fields">
                    <label>分类<select v-model="section.kind"><option v-for="(label, key) in sectionKinds" :key="key" :value="key">{{ label }}</option></select></label>
                    <label>标题<input v-model="section.title" maxlength="200" required></label>
                  </div>
                  <label>单位 / 项目组织<input v-model="section.organization" maxlength="200"></label>
                  <div class="two-fields">
                    <label>开始月份<input v-model="section.startDate" type="month"></label>
                    <label>结束月份<input v-model="section.endDate" type="month"></label>
                  </div>
                  <label>经历内容<textarea v-model="section.content" rows="5" maxlength="6000" required></textarea></label>
                  <small>关联 {{ section.factIds.length }} 条已确认事实，手动编辑仅保存到本简历。</small>
                  <div class="actions">
                    <button type="button" :disabled="locked || index === 0" @click="move(index, -1)">上移</button>
                    <button type="button" :disabled="locked || index === draft.snapshot.sections.length - 1" @click="move(index, 1)">下移</button>
                    <button type="button" class="danger" :disabled="locked || draft.snapshot.sections.length <= 1" @click="removeSection(index)">从此简历移除</button>
                  </div>
                </article>
              </fieldset>
            </section>
          </template>

          <section class="card">
            <h2>模板与排版</h2>
            <TemplateGallery v-model="draft.design.templateId" :disabled="locked" />
            <fieldset :disabled="locked">
              <div class="two-fields">
                <label>主题色<input v-model="draft.design.color" type="color"></label>
                <label>正文字号 {{ draft.design.fontSize }} pt<input v-model.number="draft.design.fontSize" type="range" min="9" max="14" step="1"></label>
                <label>行距 {{ draft.design.lineHeight }}<input v-model.number="draft.design.lineHeight" type="range" min="1.3" max="2" step="0.1"></label>
                <label>页边距 {{ draft.design.margin }} mm<input v-model.number="draft.design.margin" type="range" min="12" max="28" step="1"></label>
              </div>
              <div class="actions"><button type="button" :disabled="locked" @click="fitOnePage">使用紧凑排版</button></div>
            </fieldset>
          </section>
        </div>

        <section class="card preview-wrap" aria-labelledby="live-preview-title">
          <div class="preview-toolbar">
            <h2 id="live-preview-title">实时内容预览</h2>
            <span v-if="view">实际分页请查看 PDF</span>
            <button v-else class="primary" :disabled="locked" @click="openSave()">保存简历</button>
          </div>
          <div class="paper-scroll" tabindex="0" role="region" aria-labelledby="live-preview-title"><ResumePreview :version="draft" /></div>
        </section>
      </div>

      <section v-if="pdfUrl" ref="pdfPanel" class="card review-panel" tabindex="-1" aria-labelledby="pdf-preview-title">
        <div class="section-heading"><h2 id="pdf-preview-title">已保存版本 · PDF 分页预览</h2><button @click="closePdfPreview">关闭</button></div>
        <p v-if="pdfInfo" role="status">{{ pdfInfo }}</p>
        <iframe :src="`${pdfUrl}#navpanes=0`" title="已保存版本 PDF 预览" class="pdf-frame"></iframe>
      </section>
      <section v-if="proposal" id="candidate-review" class="card review-panel">
        <div class="section-heading"><h2>审核修改并创建新版本</h2><button :disabled="busy" @click="proposal = null; selected = []">放弃候选</button></div>
        <p v-if="staleProposal || dirty" class="error">当前内容已变化，请基于保存后的版本重新生成候选。</p>
        <p v-else-if="proposal.status !== 'READY'" class="error">候选存在事实冲突，请先补充经历或澄清要求。</p>
        <div class="candidate-list">
          <article v-for="section in edits" :key="section.sectionId" class="candidate-item">
            <label><input v-model="selected" type="checkbox" :value="section.sectionId" :disabled="busy || staleProposal || dirty"><strong>{{ oldSection(section) ? '优化表达' : '补入经历' }} · {{ section.title }}</strong></label>
            <div class="compare"><div><small>当前内容</small><p>{{ oldSection(section)?.content || '当前简历未使用此经历' }}</p></div><div><small>候选内容</small><p>{{ section.content }}</p></div></div>
            <small v-for="check in proposal.checks.filter(c => c.sectionId === section.sectionId)" :key="check.sectionId">依据：{{ check.reason }}<span v-for="(evidence, i) in check.evidence" :key="i"> · {{ evidence.quote }}</span></small>
          </article>
        </div>
        <div class="actions">
          <button class="primary" :disabled="busy || dirty || staleProposal || proposal.status !== 'READY' || !selected.length" @click="confirm">{{ busy ? '校验并保存中…' : `采纳 ${selected.length} 项并保存新版本` }}</button>
          <span class="muted">保存前会再次检查所选内容与版本。</span>
        </div>
      </section>
    </template>
    <SaveResumeDialog v-if="saveDialog" :initial-name="name" :busy="busy" :name-locked="!!firstPending" :error="error" @confirm="save" @cancel="cancelSave" />
  </ResumeLayout>
</template>
<style scoped src="../workspace.css"></style>

<style scoped>
.version-link { display: inline-flex; align-items: center; gap: 7px; font-size: 14px; text-decoration: none; }
.version-link:hover { text-decoration: underline; text-underline-offset: 3px; }
.workspace-toolbar {
  position: sticky; top: 50px; z-index: 9; display: flex; align-items: center; justify-content: space-between;
  gap: 16px; min-height: 68px; padding: 11px 18px; margin-bottom: 16px;
}
.document-identity, .toolbar-actions, .pdf-actions, .preview-toolbar { display: flex; align-items: center; }
.document-identity { min-width: 0; gap: 12px; }
.document-icon {
  position: relative; flex: none; width: 35px; height: 39px; border: 1px solid #bed4eb; border-radius: 9px;
  background: linear-gradient(145deg, #fff, #e2efff); box-shadow: inset 0 1px 1px #fff;
}
.document-icon::before {
  content: ''; position: absolute; inset: 8px 9px; border: 1.5px solid #5279aa; border-radius: 2px;
}
.document-icon::after {
  content: ''; position: absolute; top: 15px; left: 13px; width: 7px; height: 1px; background: #5279aa;
  box-shadow: 0 4px #5279aa, 0 8px #5279aa;
}
.document-meta { min-width: 0; }
.document-meta strong { display: block; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-size: 16px; }
.save-status { display: inline-flex; align-items: center; gap: 6px; margin-top: 3px; color: var(--studio-muted); font-size: 12px; }
.save-status::before { content: ''; width: 6px; height: 6px; border-radius: 50%; background: #338269; }
.save-status.pending::before { background: #a47522; }
.save-status.failed::before { background: #a6453a; }
.toolbar-actions, .pdf-actions { flex: none; gap: 8px; }
.pdf-actions { margin-left: 3px; padding-left: 13px; border-left: 1px solid var(--studio-line); }
.draft-hint { padding: 15px 20px; margin-bottom: 16px; }
.draft-hint p { margin: 5px 0 0; color: var(--studio-muted); font-size: 14px; line-height: 1.65; }
.draft-hint button { margin-top: 10px; }
.basis-update { display: flex; align-items: center; justify-content: space-between; gap: 14px; margin: 12px 0; padding: 11px 16px; border: 1px solid #dccaab; border-radius: 10px; color: #714b1d; background: #fff7e7e0; font-size: 14px; }
.basis-update button { flex: none; }
.editor-controls { display: grid; min-width: 0; gap: 16px; }
.editor-target, .fact-picker {
  padding: 14px 16px; border: 1px solid var(--studio-line); border-radius: 12px;
  color: var(--studio-ink); background: var(--studio-wash); font-size: 14px;
}
.editor-target, .fact-picker summary { overflow-wrap: anywhere; }
.fact-picker summary { color: var(--studio-ink); font-weight: 600; cursor: pointer; }
.editor-target :deep(summary) { font-size: 14px; color: var(--studio-ink); }
.editor-target :deep(.search) { gap: 8px; margin: 12px 0; }
.editor-target :deep(.search label) { min-width: 0; color: var(--studio-muted); }
.editor-target :deep(.search input), .editor-target :deep(button) { border: 1px solid #b7cce2; border-radius: 8px; background: #ffffffd4; color: var(--studio-ink); }
.editor-target :deep(.search input) { min-height: 36px; padding: 8px 10px; }
.editor-target :deep(button) { padding: 8px 11px; color: var(--studio-accent); }
.editor-target :deep(button:hover:not(:disabled)) { border-color: #93b3dc; background: #fff; }
.editor-target :deep(.tag), .editor-target :deep(a) { color: var(--studio-accent); }
.editor-target :deep(.selected) { position: relative; }
.editor-target :deep(.selected > .tag) { display: block; padding-right: 65px; }
.editor-target :deep(.selected > button) { position: absolute; top: -5px; right: 0; padding: 4px 6px; border: 0; background: transparent; font-size: 12px; }
.editor-target :deep(.selected + details) { margin-top: 10px; padding-top: 10px; border-top: 1px solid var(--studio-line); }
.editor-target :deep(.results:empty) { display: none; }
.editor-target :deep(.results li) { border-color: var(--studio-line); }
.editor-target :deep(small), .editor-target :deep(p:not(.error)) { color: var(--studio-muted); font-size: 13px; }
.editor-target :deep(.pagination) { font-size: 13px; }
.editor-target :deep(:focus-visible), .paper-scroll:focus-visible { outline: 2px solid var(--studio-accent); outline-offset: 2px; }
.fact-picker > a { display: block; margin-top: 12px; font-size: 13px; }
.fact-option { display: flex; align-items: center; justify-content: space-between; gap: 10px; margin-top: 10px; padding: 12px; border: 1px solid var(--studio-line); border-radius: 9px; background: #ffffffa8; }
.fact-option > div { min-width: 0; }
.fact-option > button { flex: none; }
.excerpt { display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; margin-top: 4px; color: var(--studio-muted); font-size: 12px; line-height: 1.7; }
.experience-editor { margin-top: 18px; padding-top: 17px; border-top: 1px solid var(--studio-line); }
.experience-editor h3 { margin: 0; }
.experience-editor .actions { margin-top: 12px; }
.experience-editor .danger { margin-left: auto; }
.preview-wrap {
  --preview-top: 130px;
  position: sticky; top: var(--preview-top); min-width: 0; align-self: start; padding: 0;
}
.draft-grid .preview-wrap { --preview-top: 56px; }
.preview-toolbar { justify-content: space-between; gap: 10px; min-height: 53px; padding: 10px 18px; }
.preview-toolbar h2 { margin: 0; font-size: 17px; }
.preview-toolbar span { color: var(--studio-muted); font-size: 12px; }
.paper-scroll {
  padding: 13px; max-height: calc(100dvh - var(--preview-top) - 70px); overflow: auto;
  border-top: 1px solid var(--studio-line); border-radius: 0 0 16px 16px; background: #aec4dd44;
}
.review-panel { margin-top: 18px; scroll-margin-top: 134px; }
.pdf-frame { width: 100%; height: 75vh; margin-top: 16px; border: 1px solid var(--studio-line); border-radius: 10px; }
.candidate-list { display: grid; gap: 12px; margin-top: 14px; }
.candidate-item { padding: 15px; border: 1px solid var(--studio-line); border-radius: 12px; background: #ffffff80; }
.candidate-item label { display: flex; gap: 8px; align-items: center; margin: 0; }
.candidate-item small { display: block; }
.compare { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 14px; margin-top: 12px; }
.compare p { margin: 4px 0 10px; padding: 10px; border-radius: 8px; background: var(--studio-wash); white-space: pre-wrap; overflow-wrap: anywhere; font-size: 14px; }
@media (max-width: 960px) {
  .workspace-toolbar { position: static; flex-direction: column; align-items: stretch; gap: 12px; padding: 14px; }
  .document-meta strong { white-space: normal; overflow-wrap: anywhere; }
  .toolbar-actions { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); }
  .pdf-actions {
    display: grid; grid-column: span 2; grid-template-columns: repeat(2, minmax(0, 1fr));
    margin: 0; padding: 0; border: 0;
  }
  .toolbar-actions button { min-height: 40px; }
  .editor-grid { grid-template-columns: minmax(0, 1fr); }
  .preview-wrap { position: static; }
  .preview-toolbar, .basis-update { flex-wrap: wrap; }
  .paper-scroll { max-height: none; }
}
@media (max-width: 520px) {
  .toolbar-actions, .editor-controls :deep(.templates) { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .editor-controls .card { padding: 16px; }
  .two-fields, .compare { grid-template-columns: minmax(0, 1fr); }
}
</style>
