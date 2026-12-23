<script setup lang="ts">
import { computed, onBeforeUnmount, ref, shallowRef, watch } from 'vue'
import { ApiError } from '@/shared/api/http'
import type { JobTarget } from '@/modules/jobs'
import type { CopilotConversation } from '../api/copilot'
import { createScore, getScorePanel, listScores, optimizeScore, type SavedScorePanel, type ScoreReport, type ScoreRequest } from '../api/score'
const props = defineProps<{ conversation?: CopilotConversation; disabled?: boolean; configured?: boolean }>()
const emit = defineEmits<{ optimize: [conversation: CopilotConversation]; busy: [busy: boolean] }>()
const busy = ref(false), error = ref(''), report = ref<ScoreReport | null>(null)
const hasTarget = ref(false), targetTitle = ref(''), requirements = ref(''), consent = ref(false)
const pending = ref<ScoreRequest | null>(null)
const panel = shallowRef<SavedScorePanel | null>(null)
const notice = ref('')
const formal = computed(() => props.conversation?.source === 'MODULE_SNAPSHOT')
const awaitingAdoption = computed(() => formal.value && props.conversation?.adoption?.status === 'NOT_ADOPTED'
  && ['PENDING', 'RUNNING', 'DONE'].includes(props.conversation.autoAdoption?.state ?? ''))
const versionNotice = computed(() => {
  const saved = panel.value, conversation = props.conversation
  if (!saved || !conversation) return ''
  const adoption = conversation.adoption
  const version = adoption?.status === 'ADOPTED' && adoption.versionId === saved.versionId
    ? `（第 ${adoption.versionNumber} 版）` : ''
  const changed = saved.versionId !== conversation.base.versionId || saved.revision !== conversation.base.revision
  return `评估最新保存的简历${version}。${changed ? '原对话保留当时的版本。' : ''}`
})
let selectedTarget: JobTarget | null = null
let contextGeneration = 0
const transfers = new Map<string, string>()
const labels = { FULL: '完整证据', PARTIAL: '部分证据', MISSING: '缺少证据', UNVERIFIED: '未证实' }
const dimensionLabels: Record<string, string> = { clarity: '表达清晰度', structure: '结构与信息组织', evidence: '事实支撑', specificity: '职责与成果具体性', targeting: '核心要求证据覆盖' }
function sectionTitle(sectionId: string) {
  const sections = formal.value ? panel.value?.sections : props.conversation?.base.sections
  return sections?.find(s => s.sectionId === sectionId)?.title || '相关经历'
}
function resetScore() {
  panel.value = null; report.value = null; pending.value = null; consent.value = false
  notice.value = ''; transfers.clear()
}
function edited() { report.value = null; pending.value = null; selectedTarget = null; error.value = '' }
function setBusy(value: boolean) {
  if (busy.value === value) return
  busy.value = value; emit('busy', value)
}
async function run(action: (isCurrent: () => boolean) => Promise<void>, mode: 'read' | 'write' = 'write'): Promise<void> {
  const generation = ++contextGeneration
  const isCurrent = () => generation === contextGeneration
  setBusy(true); error.value = ''; notice.value = ''
  try { await action(isCurrent) } catch (e) {
    if (!isCurrent()) return
    const stale = e instanceof ApiError && ['STALE_SCORE', 'STALE_CONTEXT'].includes(e.code)
    if (formal.value && (stale || (e instanceof ApiError && e.status === 404))) {
      resetScore()
      // Never replay a submission after the user-approved revision has changed.
      if (mode === 'write' && stale) return refresh(true)
    }
    error.value = e instanceof Error ? e.message : '评分请求失败，请重试。'
    if (e instanceof ApiError && [404, 409].includes(e.status)) report.value = null
  } finally { if (isCurrent()) setBusy(false) }
}
async function refresh(afterConflict = false): Promise<void> {
  if (!props.conversation || awaitingAdoption.value) return
  const id = props.conversation.id
  await run(async isCurrent => {
    if (formal.value) {
      const saved = await getScorePanel(id)
      if (!isCurrent()) return
      const old = panel.value
      const changed = old && (saved.versionId !== old.versionId || saved.revision !== old.revision || saved.profileRevision !== old.profileRevision)
      if (changed) resetScore()
      panel.value = saved
      report.value = saved.reports.at(-1) ?? null
      if (pending.value && report.value?.requestId === pending.value.requestId) pending.value = null
      if (afterConflict || changed) notice.value = '评分依据已更新，请核对最新版本并重新授权评分。'
      return
    }
    const reports = await listScores(id)
    if (!isCurrent() || props.conversation?.id !== id) return
    const latest = reports[reports.length - 1] ?? null
    report.value = latest
    if (latest && props.conversation.source === 'LOCAL_USER_SUPPLIED') {
      selectedTarget = latest.target
      hasTarget.value = Boolean(latest.target); targetTitle.value = latest.target?.title ?? ''
      requirements.value = latest.target?.coreRequirements.join('\n') ?? ''
    }
  }, 'read')
}
watch([() => props.conversation?.id, () => props.conversation?.base.versionId,
  () => props.conversation?.base.revision, () => props.conversation?.base.profileRevision,
  () => props.conversation?.adoption?.status, () => props.conversation?.adoption?.versionId,
  () => props.conversation?.adoption?.currentVersion, () => props.conversation?.autoAdoption?.state], () => {
  contextGeneration++
  resetScore(); error.value = ''
  hasTarget.value = false; targetTitle.value = ''; requirements.value = ''
  selectedTarget = props.conversation?.scoreOrigin?.target ?? null
  if (selectedTarget && props.conversation?.source === 'LOCAL_USER_SUPPLIED') {
    hasTarget.value = true; targetTitle.value = selectedTarget.title; requirements.value = selectedTarget.coreRequirements.join('\n')
  }
  if (props.conversation && !awaitingAdoption.value) void refresh()
  else setBusy(false)
}, { immediate: true })
onBeforeUnmount(() => { contextGeneration++; setBusy(false) })
async function score() {
  if (!props.conversation || busy.value || props.disabled || (formal.value && !panel.value)) return
  const id = props.conversation.id
  await run(async isCurrent => {
    if (!consent.value) throw new Error('请先允许将当前简历、事实及可选岗位资料发送至 DeepSeek 评分。')
    if (!pending.value) {
      pending.value = { requestId: crypto.randomUUID(), externalProcessingConsent: true }
      if (panel.value) {
        pending.value.expectedVersionId = panel.value.versionId
        pending.value.expectedRevision = panel.value.revision
      } else if (props.conversation?.source === 'LOCAL_USER_SUPPLIED' && hasTarget.value) {
        if (!targetTitle.value.trim()) { pending.value = null; throw new Error('请填写目标岗位名称。') }
        pending.value.localTarget = selectedTarget ?? { targetId: `local-${pending.value.requestId}`, revision: pending.value.requestId, title: targetTitle.value.trim(), sourceType: 'JD',
          coreRequirements: requirements.value.split('\n').map(x => x.trim()).filter(Boolean), bonusRequirements: [] }
      }
    }
    const next = await createScore(id, pending.value)
    if (isCurrent()) { report.value = next; selectedTarget = next.target; pending.value = null }
  })
}
async function optimize(suggestionId: string) {
  if (!report.value || busy.value || props.disabled) return
  const scoreId = report.value.id, key = `${scoreId}:${suggestionId}`
  if (!transfers.has(key)) transfers.set(key, crypto.randomUUID())
  await run(async isCurrent => {
    const next = await optimizeScore(scoreId, suggestionId, transfers.get(key)!)
    if (isCurrent()) emit('optimize', next)
  })
}
</script>

<template>
  <section class="score-panel" aria-label="简历评分">
    <header><div><p class="eyebrow">简历评估</p><h3>简历评分与优化建议</h3></div><span class="badge">智能评估</span></header>
    <p v-if="!conversation" class="muted">请先在对话工具中准备当前简历和事实资料，开启会话后即可评分。</p>
    <template v-else>
      <p v-if="awaitingAdoption" class="muted" role="status">正在保存优化后的简历，保存完成后会自动更新评分依据。</p>
      <p v-else-if="formal && !panel && busy" class="muted" role="status">正在读取最新保存的简历…</p>
      <p v-else class="muted">{{ formal ? versionNotice : '评估本轮手动提供的简历。' }}评分仅供参考，不代表录用概率。</p>
      <p v-if="configured === false" class="warning">AI 评分服务暂不可用，当前无法生成新评分；已有评分记录仍可查看。</p>
      <fieldset v-if="!awaitingAdoption" :disabled="busy || disabled">
        <template v-if="conversation.source === 'LOCAL_USER_SUPPLIED'">
          <label class="check"><input v-model="hasTarget" type="checkbox" @change="edited">提供目标岗位（可选）</label>
          <div v-if="hasTarget" class="target-fields">
            <label>目标岗位名称<input v-model="targetTitle" maxlength="200" @input="edited" placeholder="例如：前端开发实习生"></label>
            <label>核心要求（每行一项）<textarea v-model="requirements" rows="3" maxlength="15000" @input="edited" placeholder="粘贴真实岗位要求；没有要求时不计算岗位覆盖分"></textarea></label>
            <p class="muted">手动填写的岗位要求仅用于本次评分参考。</p>
          </div>
        </template>
        <p v-else-if="panel" class="muted">评估目标：{{ [panel.company, panel.targetTitle].filter(Boolean).join(' · ') || '未指定岗位，仅评内容质量' }}</p>
        <p v-if="notice" class="muted" role="status">{{ notice }}</p>
        <label class="check"><input v-model="consent" type="checkbox" :disabled="formal && !panel">允许将{{ formal ? '最新保存的简历' : '本轮简历' }}、事实和岗位资料发送至 AI 服务进行评分</label>
        <div class="actions"><button class="primary" :disabled="!consent" @click="score">{{ busy ? '处理中…' : pending ? '重试评分' : report ? '重新评分' : '开始评分' }}</button><button class="secondary" @click="refresh()">刷新评分结果</button></div>
      </fieldset>
      <p v-if="error" class="error" role="alert">{{ error }}</p>
      <div v-if="report" class="report" aria-live="polite">
        <div class="summary"><div><span class="overall">{{ report.overall }}</span><span>/ 100</span><p>综合参考分</p></div><div><strong>{{ report.target?.title || '简历内容质量' }}</strong><p>{{ report.targetStatus === 'NO_TARGET' ? '未指定岗位，未生成岗位匹配分' : report.targetStatus === 'NO_CORE_REQUIREMENTS' ? '岗位无核心要求，覆盖分不可计算' : '含核心要求证据覆盖，不含加分项' }}</p><small class="sr-only">基准版本 {{ report.baseVersionId }} · 内容修订 {{ report.baseRevision }}</small></div></div>
        <article v-for="dimension in report.dimensions" :key="dimension.code" class="dimension">
          <div class="dimension-title"><strong>{{ dimension.label }}</strong><span>{{ dimension.score }} 分 · 权重 {{ dimension.weight }}%</span></div>
          <progress :value="dimension.score" max="100" :aria-label="dimension.label + '得分'"></progress><p>{{ dimension.reason }}</p>
          <details v-if="dimension.evidence.length"><summary>查看原文依据</summary><blockquote v-for="(quote, index) in dimension.evidence" :key="index">{{ sectionTitle(quote.sectionId) }}：“{{ quote.quote }}”</blockquote></details>
        </article>
        <section v-if="report.requirements.length" class="coverage"><h4>核心要求与证据</h4><article v-for="requirement in report.requirements" :key="requirement.id"><strong>{{ requirement.text }}</strong><span class="badge">{{ labels[requirement.status] }}</span><p>{{ requirement.reason }}</p><blockquote v-for="(quote, index) in requirement.evidence" :key="index">{{ sectionTitle(quote.sectionId) }}：“{{ quote.quote }}”</blockquote></article></section>
        <section class="suggestions"><h4>把一项建议带入对话</h4><p class="muted">点击后会开启独立会话，保留本次评分基准。建议仅作为讨论需求，仍需事实校验和候选确认。</p><p v-if="!report.suggestions.length">本次未提出进一步建议。</p><article v-for="suggestion in report.suggestions" :key="suggestion.id"><div><span class="badge">{{ dimensionLabels[suggestion.dimension] }} · {{ sectionTitle(suggestion.sectionId) }}</span><span class="kind">{{ suggestion.kind === 'CONFIRM_FACT' ? '先核实事实' : '润色已有内容' }}</span></div><strong>{{ suggestion.issue }}</strong><p>{{ suggestion.action }}</p><button class="secondary" :disabled="busy || disabled" @click="optimize(suggestion.id)">带入对话优化</button></article></section>
        <details class="binding"><summary>评分基准与说明</summary><p>基准版本 {{ report.baseVersionId }} · 内容修订 {{ report.baseRevision }} · {{ report.createdAt ? new Date(report.createdAt).toLocaleString('zh-CN') : '' }}</p><p>事实修订 {{ report.profileRevision }}；来源 {{ report.source === 'LOCAL_USER_SUPPLIED' ? '手动核对资料' : '账号资料快照' }}。</p><p>质量等级 0–4 对应 0/25/50/75/100 分。综合分按展示权重计算；岗位核心要求按完整 1、部分 0.5、缺少/未证实 0 计算覆盖分。资料变化后需重新评分。</p></details>
      </div>
    </template>
  </section>
</template>

<style scoped>
.score-panel { margin: 14px 0; padding: 18px; border: 1px solid #cddff0; background: #f6faff; border-radius: 14px; color: #173352; }
header,.actions,.dimension-title,.summary { display: flex; justify-content: space-between; align-items: center; gap: 12px; flex-wrap: wrap; }h3 { margin: 4px 0 8px; font-size: 18px; }h4 { margin: 18px 0 10px; }.eyebrow { color: #3d6290; font-size: 11px; letter-spacing: 1px; margin: 0; font-weight: 600; }.badge { display: inline-block; background: #e6f0ff; color: #1b51c8; padding: 3px 8px; border-radius: 6px; font-size: 12px; font-weight: 550; }.muted,small { color: #536b84; font-size: 13px; line-height: 1.7; }small { display: block; }.sr-only { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); white-space: nowrap; }fieldset { border: 0; padding: 0; margin: 0; min-width: 0; }label { display: block; margin: 10px 0; font-size: 13px; }.check { display: flex; gap: 8px; align-items: flex-start; line-height: 1.7; }.check input { margin-top: 5px; accent-color: #1c51c9; }input:not([type=checkbox]),textarea { box-sizing: border-box; display: block; width: 100%; margin-top: 6px; padding: 9px 10px; border: 1px solid #bfd3e7; border-radius: 8px; font: inherit; background: #fff; color: #173352; }textarea { resize: vertical; line-height: 1.7; }.target-fields { padding-left: 16px; }button { border: 1px solid #b8cfe7; border-radius: 8px; padding: 8px 13px; font: inherit; font-size: 13px; cursor: pointer; }.primary { background: linear-gradient(#2e73fc,#1c51c9); color: white; border-color: #386beb; font-weight: 550; }.secondary { background: white; color: #1b51c8; }button:disabled { opacity: .5; cursor: not-allowed; }.warning { background: #fff5e0; color: #7c5618; border-radius: 8px; padding: 11px 12px; font-size: 13px; }.error { color: #a12d38; }.report { border-top: 1px solid #d4e2f0; margin-top: 18px; }.summary { justify-content: flex-start; padding: 18px 0; gap: 22px; }.overall { font-size: 44px; font-weight: 700; color: #1c51c9; }.summary p { margin: 5px 0; font-size: 13px; color: #4e6782; }.dimension { padding: 14px 0; border-top: 1px solid #dce7f2; font-size: 13px; line-height: 1.7; }.dimension-title span { color: #4a6584; font-size: 12px; }progress { display: block; width: 100%; height: 7px; margin: 8px 0; accent-color: #1c51c9; }blockquote { margin: 8px 0; padding: 9px 12px; border-left: 3px solid #8eb3e6; background: #eef5ff; font-size: 12px; line-height: 1.75; overflow-wrap: anywhere; }.coverage article,.suggestions article { border: 1px solid #d4e2f0; border-radius: 10px; padding: 14px; margin: 10px 0; background: #fff; line-height: 1.7; }.coverage article > .badge { margin-left: 8px; }.suggestions strong { display: block; margin-top: 8px; }.kind { margin-left: 8px; color: #546c86; font-size: 12px; }.binding { margin-top: 14px; font-size: 12px; line-height: 1.75; }summary { cursor: pointer; color: #1b51c8; }@media(max-width:640px){.score-panel{padding:14px}.target-fields{padding-left:0}.dimension-title{align-items:flex-start}}
</style>
