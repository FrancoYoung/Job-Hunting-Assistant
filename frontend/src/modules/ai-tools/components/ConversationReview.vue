<script setup lang="ts">
import { computed, onUnmounted, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import type { CopilotConversation } from '../api/copilot'
import { getConversation } from '../api/copilot'
import { confirmResume, getResume, getResumePdfFile, pdfSummary, startPdfDownload, type ResumeView } from '@/modules/resume'
import { useAccountSession, useJobJourney } from '@/modules/account'
import { ApiError } from '@/shared/api/http'
import { reviewText, reviewSectionTitle } from '../model/reviewText'
import { diffResumeText } from '../model/textDiff'
const props = defineProps<{ conversation: CopilotConversation; resumeName?: string }>()
const emit = defineEmits<{ update: [value: CopilotConversation] }>()
const account = useAccountSession(), selected = ref<string[]>([]), busy = ref(false), error = ref(''), notice = ref(''), saved = ref<ResumeView | null>(null)
const journey = useJobJourney()
const pending = ref<{ revision: number; ids: string[] } | null>(null)
const ownerEpoch = ref(account.epoch.value)
let serial = 0, alive = true
const result = computed(() => props.conversation.result)
const adopted = computed(() => props.conversation.adoption?.status === 'ADOPTED')
const adoptedSections = computed(() => adopted.value ? props.conversation.adoption?.selectedSectionIds ?? null :
  saved.value ? selected.value : null)
const formal = computed(() => props.conversation.source === 'MODULE_SNAPSHOT')
const receiptUnavailable = computed(() => formal.value && (props.conversation.adoption?.status === 'UNAVAILABLE' ||
  (!props.conversation.adoption && !saved.value)))
const awaitingReceipt = (value: CopilotConversation) => value.adoption?.status === 'NOT_ADOPTED' &&
  ['PENDING', 'RUNNING', 'DONE'].includes(value.autoAdoption?.state || '')
const processing = computed(() => awaitingReceipt(props.conversation))
const canConfirm = computed(() => ownerEpoch.value === account.epoch.value && result.value?.status === 'READY' && formal.value && !saved.value &&
  props.conversation.adoption?.status === 'NOT_ADOPTED' && !processing.value)
const title = computed(() => {
  if (adopted.value) return '这轮修改已采纳'
  if (result.value?.status !== 'READY') return '需要先澄清事实'
  if (receiptUnavailable.value) return '暂时无法确认采纳状态'
  if (saved.value) return '这轮修改已采纳'
  if (processing.value) return '正在确认自动采纳结果'
  if (props.conversation.autoAdoption?.state === 'FAILED') return '自动采纳未完成，可手动审核'
  return formal.value ? '建议已准备好，等你审核' : '本轮修改建议已生成'
})
const changed = computed(() => result.value?.proposal.candidate?.sections.filter(s => JSON.stringify(s) !== JSON.stringify(props.conversation.base.sections.find(old => old.sectionId === s.sectionId))) || [])
function sectionDiff(sectionId: string, after: string) {
  const before = props.conversation.base.sections.find(s => s.sectionId === sectionId)?.content || ''
  return { hasBefore: Boolean(before), ...diffResumeText(before, after) }
}
const downloadVersion = computed(() => adopted.value ? props.conversation.adoption?.versionId :
  saved.value?.versions.find(version => version.taskId === result.value?.proposal.taskId)?.id)
watch([() => props.conversation.id, () => result.value?.proposal.taskId, account.epoch], ([id, task, epoch], [oldId, oldTask]) => {
  if (id !== oldId || task !== oldTask) ownerEpoch.value = epoch
  serial++; selected.value = changed.value.map(s => s.sectionId); busy.value = false; error.value = ''; notice.value = ''; saved.value = null; pending.value = null
}, { immediate: true })
async function save() {
  if (busy.value || !selected.value.length || !result.value || !canConfirm.value) return
  const run = serial, epoch = account.epoch.value, conversationId = props.conversation.id, resumeId = props.conversation.base.resumeId, taskId = result.value.proposal.taskId
  const valid = () => alive && serial === run && account.epoch.value === epoch
  busy.value = true; error.value = ''
  let submitted = false
  try {
    const latest = await getConversation(conversationId)
    if (!valid()) return
    if (latest.adoption?.status !== 'NOT_ADOPTED' || awaitingReceipt(latest)) {
      emit('update', latest)
      return
    }
    if (!pending.value) { const view = await getResume(resumeId); if (!valid()) return; pending.value = { revision: view.revision, ids: [...selected.value] } }
    const input = pending.value
    submitted = true
    const value = await confirmResume(resumeId, input.revision, taskId, input.ids)
    if (!valid()) return
    saved.value = value; pending.value = null; notice.value = '已保存新版本，原版本保留。可以下载 PDF。'
    try { const receipt = await getConversation(conversationId); if (valid()) emit('update', receipt) }
    catch { /* D's successful save remains authoritative; the PDF uses its returned version ID. */ }
  } catch (e) {
    if (!valid()) return
    if (submitted && e instanceof ApiError && e.status >= 400 && e.status < 500 && e.status !== 408 && e.code !== 'RESUME_CONFIRMING') {
      pending.value = null
    }
    error.value = e instanceof Error ? e.message : '保存未确认成功，请刷新或重试同一次保存。'
  }
  finally { if (valid()) busy.value = false }
}
watch([() => props.conversation.id, () => result.value?.proposal.taskId, processing, account.epoch], ([id, taskId, active, epoch], _, onCleanup) => {
  if (!active || !taskId || ownerEpoch.value !== epoch) return
  const controller = new AbortController()
  let timer: ReturnType<typeof setTimeout>
  const valid = () => !controller.signal.aborted && alive && account.epoch.value === epoch &&
    props.conversation.id === id && result.value?.proposal.taskId === taskId && processing.value
  async function poll() {
    if (!valid()) return
    try {
      const value = await getConversation(id, controller.signal)
      if (valid() && (value.adoption?.status !== props.conversation.adoption?.status ||
        value.autoAdoption?.state !== props.conversation.autoAdoption?.state)) emit('update', value)
    } catch { /* The current receipt remains authoritative until a read succeeds. */ }
    if (valid()) timer = setTimeout(poll, 2000)
  }
  timer = setTimeout(poll, 1000)
  onCleanup(() => { clearTimeout(timer); controller.abort() })
}, { immediate: true })
async function download() {
  if (!downloadVersion.value || busy.value || ownerEpoch.value !== account.epoch.value) return
  const run = serial, epoch = account.epoch.value, id = props.conversation.base.resumeId, versionId = downloadVersion.value
  const valid = () => alive && run === serial && epoch === account.epoch.value
  busy.value = true; error.value = ''; notice.value = ''
  try {
    const expected = saved.value?.versions.find(v => v.id === versionId)?.snapshot.revision
    const pdf = await getResumePdfFile(id, versionId, expected)
    if (!valid() || downloadVersion.value !== versionId) return
    startPdfDownload(pdf, saved.value?.name || props.resumeName || '优化后的简历')
    notice.value = '已发起 PDF 下载。' + pdfSummary(pdf)
    if (!pdf.current || !pdf.revision) return
    const progress = journey.state.value
    if (!progress.active || progress.resumeId !== id || !progress.targetId) return
    try {
      const latest = await getResume(id)
      const snapshot = latest.versions.find(version => version.id === versionId)?.snapshot
      const state = journey.state.value
      if (!valid() || !state.active || state.resumeId !== id || !snapshot?.targetId || snapshot.targetId !== state.targetId) return
      if (latest.currentVersionId === versionId && snapshot.revision === pdf.revision) {
        journey.resume(id, versionId, snapshot.targetId, pdf.revision)
        journey.exported(id, versionId, snapshot.targetId, pdf.revision)
      } else notice.value = '已发起下载。简历有更新，请重新核对当前版本。'
    } catch {
      if (valid()) notice.value = '已发起 PDF 下载，暂时无法核对向导进度。'
    }
  } catch (e) { if (valid()) error.value = e instanceof Error ? e.message : 'PDF 下载失败，请重试。' }
  finally { if (valid()) busy.value = false }
}
onUnmounted(() => { alive = false; serial++ })
</script>
<template>
  <section v-if="result" class="review-card" aria-labelledby="suggestions-title">
    <span class="review-kicker">本轮修改建议</span><h2 id="suggestions-title">{{ title }}</h2>
    <ul><li v-for="change in result.proposal.changes" :key="change">{{ reviewText(conversation, change) }}</li></ul>
    <p v-for="conflict in result.proposal.conflicts" :key="conflict" class="review-conflict">{{ reviewText(conversation, conflict) }}</p>
    <details v-if="result.proposal.candidate" open>
      <summary>{{ canConfirm ? '选择要采纳的段落并查看对比' : adopted ? '查看本轮候选与实际采纳范围' : '查看候选内容对比' }}</summary>
      <p v-if="adopted && !adoptedSections" class="review-note">这份历史回执未记录逐段采纳范围。</p>
      <article v-for="section in changed" :key="section.sectionId">
        <h3>
          <label v-if="canConfirm"><input v-model="selected" type="checkbox" :value="section.sectionId" :disabled="busy || !!pending"> {{ section.title }}</label>
          <label v-else-if="adoptedSections && !receiptUnavailable"><input type="checkbox" disabled :checked="adoptedSections.includes(section.sectionId)"> {{ section.title }} · {{ adoptedSections.includes(section.sectionId) ? '已采纳' : '未采纳' }}</label>
          <template v-else>{{ section.title }}</template>
        </h3>
        <div class="review-compare">
          <div><small>修改前</small><p v-if="!sectionDiff(section.sectionId, section.content).hasBefore" class="empty-before">当前简历尚未使用此经历</p><p v-else><template v-for="(seg, idx) in sectionDiff(section.sectionId, section.content).left" :key="idx"><del v-if="seg.type === 'del'" class="diff-del">{{ seg.text }}</del><template v-else>{{ seg.text }}</template></template></p></div>
          <div><small>修改建议</small><p><template v-for="(seg, idx) in sectionDiff(section.sectionId, section.content).right" :key="idx"><ins v-if="seg.type === 'add'" class="diff-add">{{ seg.text }}</ins><template v-else>{{ seg.text }}</template></template></p></div>
        </div>
      </article>
    </details>
    <details><summary>查看事实依据与核对结果</summary><p v-for="check in result.checks" :key="check.sectionId"><strong>{{ check.status === 'SUPPORTED' ? '✓' : '待核对' }} {{ reviewSectionTitle(conversation, check.sectionId) || '相关经历' }}</strong>：{{ check.reason }}<small v-for="(evidence, i) in check.evidence" :key="i">依据：{{ evidence.quote }}</small></p></details>
    <RouterLink v-if="adopted && conversation.adoption?.versionId" class="review-submit" :to="{ path: '/resumes/versions', query: { id: conversation.base.resumeId, versionId: conversation.adoption.versionId } }">查看已保存版本 →</RouterLink>
    <button v-else-if="canConfirm" class="review-submit" :disabled="busy || !selected.length" @click="() => save()">{{ busy ? '正在核对并保存…' : pending ? '重试本次确认保存' : `确认采纳 ${selected.length} 项并保存简历` }}</button>
    <button v-if="downloadVersion && !receiptUnavailable" class="review-submit download-button" :disabled="busy" @click="download">下载已保存简历 PDF ↓</button>
    <RouterLink v-if="canConfirm && !pending && !busy" class="advanced-edit" :to="{ path: '/resumes/editor', query: { id: conversation.base.resumeId, conversationId: conversation.id } }">进入完整工作台审核 →</RouterLink>
    <p v-if="notice" role="status" class="review-note">{{ notice }}</p><p v-if="error" role="alert" class="review-conflict">{{ error }}</p>
    <p v-if="result.status === 'READY' && receiptUnavailable" class="review-note">简历可能已删除或暂时无法读取。可点“刷新状态”重新查询采纳记录。</p>
    <p v-else-if="processing" class="review-note" role="status">服务器正在核对保存结果。关闭页面后仍会继续处理。</p>
    <p v-else-if="canConfirm && conversation.autoAdoption?.state === 'FAILED'" class="review-conflict">{{ conversation.autoAdoption.message || '请核对候选后手动选择要保存的段落。' }}</p>
  </section>
</template>
<style scoped>
.review-card{padding:24px;border:1px solid #dbe5ee;border-radius:16px;background:#f5f9fd;margin:26px 0;color:#1d3249}.review-kicker{font-size:11px;color:#55758d;letter-spacing:1px}h2{font-size:20px;margin:10px 0}h3{font-size:14px;margin-top:20px}.review-card li,.review-card p{font-size:13px;line-height:1.9}details{margin-top:18px;font-size:12px}summary{cursor:pointer}.review-compare{display:grid;grid-template-columns:1fr 1fr;gap:12px}.review-compare>div{padding:14px;background:white;border:1px solid #d5e3ef;border-radius:10px;min-width:0}.review-compare p{white-space:pre-wrap;overflow-wrap:anywhere}small{display:block;color:#365d79;font-size:11px}.review-submit{display:inline-block;margin-top:22px;background:#365d79;color:white;border-radius:8px;padding:11px 15px;font-size:13px;text-decoration:none}.review-note{font-size:11px!important;color:#597489}.review-conflict{color:#a35637}@media(max-width:600px){.review-compare{grid-template-columns:1fr}.review-card{padding:18px}}
</style>
<style scoped>.review-submit{border:0;font:inherit;font-size:13px;cursor:pointer}.review-submit:disabled{opacity:.55;cursor:default}.download-button{margin-left:10px;background:#1c51c9}.advanced-edit{display:block;color:#1c51c9;font-size:12px;margin-top:15px}.review-card input{accent-color:#1c51c9}.review-card h3 label{cursor:pointer}.diff-del{background:#fde8e8;color:#9b2c2c;text-decoration:line-through;border-radius:3px;padding:0 2px}.diff-add{background:#e3f7eb;color:#176138;text-decoration:none;border-radius:3px;padding:0 2px}.empty-before{color:#6a8096;font-style:italic}</style>
