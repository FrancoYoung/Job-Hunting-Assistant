<script setup lang="ts">
import { onBeforeUnmount, ref, watch } from 'vue'
import { ApiError } from '@/shared/api/http'
import type { JobTarget } from '@/modules/jobs'
import type { CopilotConversation } from '../api/copilot'
import { createScore, listScores, optimizeScore, type ScoreReport, type ScoreRequest } from '../api/score'
const props = defineProps<{ conversation?: CopilotConversation; disabled?: boolean; configured?: boolean }>()
const emit = defineEmits<{ optimize: [conversation: CopilotConversation]; busy: [busy: boolean] }>()
const busy = ref(false), error = ref(''), report = ref<ScoreReport | null>(null)
const hasTarget = ref(false), targetTitle = ref(''), requirements = ref(''), consent = ref(false)
const pending = ref<ScoreRequest | null>(null)
let selectedTarget: JobTarget | null = null
let contextGeneration = 0
const transfers = new Map<string, string>()
const labels = { FULL: '完整证据', PARTIAL: '部分证据', MISSING: '缺少证据', UNVERIFIED: '未证实' }
const dimensionLabels: Record<string, string> = { clarity: '表达清晰度', structure: '结构与信息组织', evidence: '事实支撑', specificity: '职责与成果具体性', targeting: '核心要求证据覆盖' }
function edited() { report.value = null; pending.value = null; selectedTarget = null; error.value = '' }
async function run(action: (isCurrent: () => boolean) => Promise<void>) {
  const generation = contextGeneration
  const isCurrent = () => generation === contextGeneration
  busy.value = true; emit('busy', true); error.value = ''
  try { await action(isCurrent) } catch (e) {
    if (!isCurrent()) return
    error.value = e instanceof Error ? e.message : '评分请求失败，请重试。'
    if (e instanceof ApiError && [404, 409].includes(e.status)) report.value = null
  } finally { if (isCurrent()) { busy.value = false; emit('busy', false) } }
}
async function refresh() {
  if (!props.conversation) return
  const id = props.conversation.id
  await run(async isCurrent => {
    const reports = await listScores(id)
    if (!isCurrent() || props.conversation?.id !== id) return
    const latest = reports[reports.length - 1] ?? null
    report.value = latest
    if (latest && props.conversation.source === 'LOCAL_USER_SUPPLIED') {
      selectedTarget = latest.target
      hasTarget.value = Boolean(latest.target); targetTitle.value = latest.target?.title ?? ''
      requirements.value = latest.target?.coreRequirements.join('\n') ?? ''
    }
  })
}
watch([() => props.conversation?.id, () => props.conversation?.base.versionId,
  () => props.conversation?.base.revision, () => props.conversation?.base.profileRevision], () => {
  contextGeneration++
  report.value = null; pending.value = null; error.value = ''; consent.value = false
  hasTarget.value = false; targetTitle.value = ''; requirements.value = ''; transfers.clear()
  selectedTarget = props.conversation?.scoreOrigin?.target ?? null
  if (selectedTarget && props.conversation?.source === 'LOCAL_USER_SUPPLIED') {
    hasTarget.value = true; targetTitle.value = selectedTarget.title; requirements.value = selectedTarget.coreRequirements.join('\n')
  }
  if (props.conversation) void refresh()
  else if (busy.value) { busy.value = false; emit('busy', false) }
}, { immediate: true })
onBeforeUnmount(() => { contextGeneration++ })
async function score() {
  if (!props.conversation || busy.value || props.disabled) return
  const id = props.conversation.id
  await run(async isCurrent => {
    if (!consent.value) throw new Error('请先允许将当前简历、事实及可选岗位资料发送至 DeepSeek 评分。')
    if (!pending.value) {
      pending.value = { requestId: crypto.randomUUID(), externalProcessingConsent: true }
      if (props.conversation?.source === 'LOCAL_USER_SUPPLIED' && hasTarget.value) {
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
    <header><div><p class="eyebrow">RESUME REVIEW</p><h3>简历评分与优化建议</h3></div><span class="badge">质量规则 v1</span></header>
    <p v-if="!conversation" class="muted">请先在对话工具中准备当前简历和事实资料，开启会话后即可评分。</p>
    <template v-else>
      <p class="muted">评估本轮冻结的简历。无岗位目标时只评内容质量；评分是 AI 辅助审阅，不代表录用概率。</p>
      <p v-if="configured === false" class="warning">DeepSeek 密钥留空，当前不会生成新评分。已有评分仍可查看；配置后端密钥并重启后，可在未过期会话中继续评分。</p>
      <fieldset :disabled="busy || disabled">
        <template v-if="conversation.source === 'LOCAL_USER_SUPPLIED'">
          <label class="check"><input v-model="hasTarget" type="checkbox" @change="edited">提供目标岗位（可选）</label>
          <div v-if="hasTarget" class="target-fields">
            <label>目标岗位名称<input v-model="targetTitle" maxlength="200" @input="edited" placeholder="例如：前端开发实习生"></label>
            <label>核心要求（每行一项）<textarea v-model="requirements" rows="3" maxlength="15000" @input="edited" placeholder="粘贴真实岗位要求；没有要求时不计算岗位覆盖分"></textarea></label>
            <p class="muted">手动岗位资料仅用于本次联调，不代表 C 已确认的岗位画像。</p>
          </div>
        </template>
        <p v-else class="muted">岗位目标由服务端读取：{{ conversation.base.targetId || '未指定岗位，仅评内容质量' }}</p>
        <label class="check"><input v-model="consent" type="checkbox">允许将本轮简历、事实和岗位资料发送至 DeepSeek 评分</label>
        <div class="actions"><button class="primary" :disabled="!consent" @click="score">{{ busy ? '处理中…' : pending ? '重试评分' : report ? '重新评分' : '开始评分' }}</button><button class="secondary" @click="refresh">刷新评分结果</button></div>
      </fieldset>
      <p v-if="error" class="error" role="alert">{{ error }}</p>
      <div v-if="report" class="report" aria-live="polite">
        <div class="summary"><div><span class="overall">{{ report.overall }}</span><span>/ 100</span><p>综合参考分</p></div><div><strong>{{ report.target?.title || '简历内容质量' }}</strong><p>{{ report.targetStatus === 'NO_TARGET' ? '未指定岗位，未生成岗位匹配分' : report.targetStatus === 'NO_CORE_REQUIREMENTS' ? '岗位无核心要求，覆盖分不可计算' : '含核心要求证据覆盖，不含加分项' }}</p><small>基准版本 {{ report.baseVersionId }} · 内容修订 {{ report.baseRevision }}</small></div></div>
        <article v-for="dimension in report.dimensions" :key="dimension.code" class="dimension">
          <div class="dimension-title"><strong>{{ dimension.label }}</strong><span>{{ dimension.score }} 分 · 权重 {{ dimension.weight }}%</span></div>
          <progress :value="dimension.score" max="100" :aria-label="dimension.label + '得分'"></progress><p>{{ dimension.reason }}</p>
          <details v-if="dimension.evidence.length"><summary>查看原文依据</summary><blockquote v-for="(quote, index) in dimension.evidence" :key="index">{{ quote.sectionId }}：“{{ quote.quote }}”<small>事实引用 {{ quote.factIds.join('、') || '未关联事实' }}</small></blockquote></details>
        </article>
        <section v-if="report.requirements.length" class="coverage"><h4>核心要求与证据</h4><article v-for="requirement in report.requirements" :key="requirement.id"><strong>{{ requirement.text }}</strong><span class="badge">{{ labels[requirement.status] }}</span><p>{{ requirement.reason }}</p><blockquote v-for="(quote, index) in requirement.evidence" :key="index">{{ quote.sectionId }}：“{{ quote.quote }}”<small>事实引用 {{ quote.factIds.join('、') || '无' }}</small></blockquote></article></section>
        <section class="suggestions"><h4>把一项建议带入对话</h4><p class="muted">点击后会开启独立会话，保留本次评分基准。建议仅作为讨论需求，仍需事实校验和候选确认。</p><p v-if="!report.suggestions.length">本次未提出进一步建议。</p><article v-for="suggestion in report.suggestions" :key="suggestion.id"><div><span class="badge">{{ dimensionLabels[suggestion.dimension] }} · {{ suggestion.sectionId }}</span><span class="kind">{{ suggestion.kind === 'CONFIRM_FACT' ? '先核实事实' : '润色已有内容' }}</span></div><strong>{{ suggestion.issue }}</strong><p>{{ suggestion.action }}</p><button class="secondary" :disabled="busy || disabled" @click="optimize(suggestion.id)">带入对话优化</button></article></section>
        <details class="binding"><summary>评分基准与口径</summary><p>规则 {{ report.rubricVersion }} · 模型 {{ report.model }} · {{ new Date(report.createdAt).toLocaleString() }}</p><p>事实修订 {{ report.profileRevision }}；岗位修订 {{ report.target?.revision || '无' }}；来源 {{ report.source === 'LOCAL_USER_SUPPLIED' ? '手动核对资料' : '账号资料快照' }}。</p><p class="hash">内容指纹 {{ report.contextHash }}</p><p>质量等级 0–4 对应 0/25/50/75/100 分。综合分按展示权重计算；岗位核心要求按完整 1、部分 0.5、缺少/未证实 0 计算覆盖分。资料变化后需重新评分。</p></details>
      </div>
    </template>
  </section>
</template>

<style scoped>
.score-panel { margin: 24px 0; padding: 22px; border: 1px solid #d6e4da; background: #f9fcfa; border-radius: 14px; color: #244232; }
header,.actions,.dimension-title,.summary { display: flex; justify-content: space-between; align-items: center; gap: 14px; flex-wrap: wrap; }h3 { margin: 4px 0 8px; font-size: 21px; }h4 { margin: 22px 0 12px; }.eyebrow { color: #60806b; font-size: 11px; letter-spacing: 1.8px; margin: 0; }.badge { display: inline-block; background: #e7f0e9; color: #376347; padding: 4px 8px; border-radius: 6px; font-size: 12px; }.muted,small { color: #687c6f; font-size: 13px; line-height: 1.7; }small { display: block; }fieldset { border: 0; padding: 0; margin: 0; min-width: 0; }label { display: block; margin: 12px 0; font-size: 14px; }.check { display: flex; gap: 8px; align-items: flex-start; line-height: 1.7; }.check input { margin-top: 5px; }input:not([type=checkbox]),textarea { box-sizing: border-box; display: block; width: 100%; margin-top: 7px; padding: 10px; border: 1px solid #c6d7ca; border-radius: 8px; font: inherit; background: #fff; }textarea { resize: vertical; line-height: 1.7; }.target-fields { padding-left: 22px; }button { border: 1px solid #bdd1c4; border-radius: 8px; padding: 10px 14px; font: inherit; font-size: 14px; cursor: pointer; }.primary { background: #276749; color: white; border-color: #276749; }.secondary { background: white; color: #315d42; }button:disabled { opacity: .5; cursor: not-allowed; }.warning { background: #fff3db; color: #7b5a1e; border-radius: 8px; padding: 12px; font-size: 13px; }.error { color: #a12d38; }.report { border-top: 1px solid #d6e4da; margin-top: 22px; }.summary { justify-content: flex-start; padding: 22px 0; gap: 26px; }.overall { font-size: 48px; font-weight: 700; color: #276749; }.summary p { margin: 5px 0; font-size: 13px; color: #63786a; }.dimension { padding: 16px 0; border-top: 1px solid #e0e9e2; font-size: 14px; line-height: 1.7; }.dimension-title span { color: #557361; font-size: 13px; }progress { display: block; width: 100%; height: 8px; margin: 10px 0; accent-color: #39805a; }blockquote { margin: 10px 0; padding: 10px 14px; border-left: 3px solid #9abaA5; background: #eff5f0; font-size: 13px; line-height: 1.8; overflow-wrap: anywhere; }.coverage article,.suggestions article { border: 1px solid #dbe6de; border-radius: 10px; padding: 16px; margin: 12px 0; background: #fff; line-height: 1.7; }.coverage article > .badge { margin-left: 10px; }.suggestions strong { display: block; margin-top: 10px; }.kind { margin-left: 10px; color: #687b6c; font-size: 12px; }.binding { margin-top: 18px; font-size: 13px; line-height: 1.8; }summary { cursor: pointer; }.hash { overflow-wrap: anywhere; }@media(max-width:640px){.score-panel{padding:15px}.target-fields{padding-left:0}.dimension-title{align-items:flex-start}}
</style>
