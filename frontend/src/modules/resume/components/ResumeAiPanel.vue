<script setup lang="ts">
import { computed, onBeforeUnmount, watch } from 'vue'
import { useAccountSession } from '@/modules/account'
import type { SavedResumeRevisionV1 } from '../api/contracts-v1'
import { aiApi } from '../api/ai'
import { AiController } from '../editor/ai'
const props = defineProps<{ saved: SavedResumeRevisionV1; dirty: boolean; saving: boolean; candidateTaskId?: string; scoreTaskId?: string }>()
const emit = defineEmits<{ task: [kind: 'candidate' | 'score', taskId: string]; loadSaved: [] }>()
const session = useAccountSession(), ai = new AiController(aiApi, undefined, undefined, (kind, id) => emit('task', kind, id)), state = ai.state
const candidateLabel = computed(() => ({ PENDING: '正在生成与校验候选', READY: '候选可供确认', BLOCKED: '候选存在冲突', CONFIRMED: '候选已保存', ABANDONED: '候选已放弃', FAILED: '候选生成失败', STALE: '候选基准已过期', EXPIRED: '候选已过期' })[state.candidate?.state ?? 'PENDING'])
const hasUnverified = computed(() => props.saved.document.sections.some(s => s.entries.some(e => e.bullets.some(b => b.verification === 'MANUAL_UNVERIFIED'))))
watch(() => props.saved, saved => {
  const changed = state.saved?.resumeId !== saved.resumeId
  ai.setContext(saved, props.dirty || props.saving)
  if (changed) {
    void ai.capabilities()
    if (props.candidateTaskId) void ai.checkCandidate(props.candidateTaskId)
    if (props.scoreTaskId) void ai.checkScore(props.scoreTaskId)
  }
}, { immediate: true })
watch(() => [props.dirty, props.saving], () => ai.setContext(props.saved, props.dirty || props.saving), { flush: 'sync' })
watch(() => props.candidateTaskId, id => { if (id && state.candidate?.taskId !== id) void ai.checkCandidate(id) })
watch(() => props.scoreTaskId, id => { if (id && state.score?.taskId !== id) void ai.checkScore(id) })
watch(session.epoch, () => ai.clear(), { flush: 'sync' })
onBeforeUnmount(() => ai.clear())
</script>
<template>
  <section class="resume-card resume-ai" aria-label="AI 候选与评分">
    <div class="resume-section-heading"><h2>AI 候选与评分</h2><button class="resume-small" :disabled="state.checking" @click="ai.capabilities()">{{ state.checking ? '检查中…' : '检查 AI 服务' }}</button></div>
    <p class="resume-hint">优化结果先作为候选查看，经你确认后才保存为新版本。评分只作辅助审阅，不代表事实已确认或录用概率。</p>
    <p v-if="!state.capabilities?.candidatesReady && !state.capabilities?.scoresReady" class="resume-note" role="status">AI 服务尚未提供适配当前简历的接口。候选与评分暂不可用，仍可手动编辑、保存和导出。</p>
    <p v-else-if="!state.capabilities.candidatesReady || !state.capabilities.scoresReady" class="resume-note">部分 AI 服务尚未就绪，已可用的功能仍可使用。</p>
    <p v-if="state.capabilityError" class="resume-error" role="alert">{{ state.capabilityError }}</p>
    <p v-if="hasUnverified" class="resume-note">正文包含手工新增或改写的内容，尚未通过事实库确认。质量评分不会将其标记为已确认事实；生成候选前需先核实。</p>
    <p v-if="!saved.basis" class="resume-hint">当前保存内容尚未关联已确认经历与岗位依据，AI 候选与岗位评分需要这些依据。</p>
    <p v-if="dirty || saving" class="resume-note">有未保存内容或正在保存，先完成保存再进行 AI 操作；已有评分对当前输入已过期。</p>
    <p v-if="state.notice" class="resume-success" role="status">{{ state.notice }}</p>
    <div class="resume-ai-columns">
      <div>
        <h3>修改候选</h3>
        <label>优化需求<textarea v-model="state.message" aria-label="简历优化需求" rows="3" maxlength="2000" placeholder="例如：精简已有职责描述，不添加技术栈或成果数字" /></label>
        <button class="resume-secondary" :disabled="!state.capabilities?.candidatesReady || !ai.candidateInputReady || state.dirty || state.candidateWorking || state.mutationWorking" @click="ai.createCandidate()">{{ state.candidateWorking ? '正在处理候选…' : '生成或重试本次候选' }}</button>
        <button v-if="state.candidate && ['FAILED', 'BLOCKED', 'ABANDONED', 'STALE', 'EXPIRED'].includes(state.candidate.state)" class="resume-small" :disabled="!state.capabilities?.candidatesReady || !ai.candidateInputReady || state.dirty || state.candidateWorking || state.mutationWorking" @click="ai.createCandidate(true)">发起新的候选任务</button>
        <p v-if="state.candidateError" class="resume-error" role="alert">{{ state.candidateError }}</p>
        <div v-if="state.candidate" aria-live="polite">
          <h4>{{ candidateLabel }}</h4>
          <p class="resume-hint">候选基准修订：{{ state.candidate.baseRevision.slice(0, 8) }}</p>
          <p v-if="!ai.candidateCurrent && !['CONFIRMED', 'ABANDONED'].includes(state.candidate.state)" class="resume-note">候选已不适用于当前保存内容，不能确认；请以最新修订重新生成。</p>
          <h4 v-if="state.candidate.changes.length">修改清单</h4><ul><li v-for="(change, index) in state.candidate.changes" :key="index">{{ change }}</li></ul>
          <h4 v-if="state.candidate.conflicts.length">事实冲突</h4><ul class="resume-error"><li v-for="(conflict, index) in state.candidate.conflicts" :key="index">{{ conflict }}</li></ul>
          <details v-if="state.candidate.candidateDocument"><summary>候选正文（未确认前不属于正式简历）</summary>
            <h4>{{ state.candidate.candidateDocument.header.name }}</h4><p>{{ state.candidate.candidateDocument.header.headline }}</p>
            <ul><li v-for="(contact, index) in state.candidate.candidateDocument.header.contacts" :key="index">{{ contact.label }}：{{ contact.value }} {{ contact.url }}</li></ul>
            <article v-for="section in state.candidate.candidateDocument.sections" :key="section.sectionId"><h4>{{ section.title }}</h4><div v-for="entry in section.entries" :key="entry.entryId"><strong>{{ entry.title }}</strong><p>{{ entry.subtitle }} {{ entry.period }}</p><ul><li v-for="(bullet, index) in entry.bullets" :key="index">{{ bullet.text }}<span v-if="bullet.verification === 'MANUAL_UNVERIFIED'" class="resume-hint">（未确认）</span></li></ul></div></article>
            <p class="resume-hint">字号 {{ state.candidate.candidateDocument.layout.fontSizePt }} pt · 页边距 {{ state.candidate.candidateDocument.layout.marginMm }} mm · {{ state.candidate.candidateDocument.photo ? '包含照片' : '不含照片' }}</p>
          </details>
          <div class="resume-inline-actions">
            <button class="resume-small" :disabled="state.candidateWorking || state.mutationWorking" @click="ai.checkCandidate()">检查候选状态</button>
            <button v-if="!['CONFIRMED', 'ABANDONED'].includes(state.candidate.state)" class="resume-primary" :disabled="!ai.canConfirm" @click="ai.confirm()">确认候选并保存新版本</button>
            <button v-if="!['CONFIRMED', 'ABANDONED'].includes(state.candidate.state)" class="resume-small danger" :disabled="state.mutationWorking" @click="ai.abandon()">放弃候选</button>
            <button v-if="state.candidate.state === 'CONFIRMED'" class="resume-secondary" @click="emit('loadSaved')">载入候选保存结果</button>
          </div>
          <div v-if="state.candidate.state === 'CONFIRMED'" class="resume-note">
            <p>正文已保存。{{ state.notification?.state === 'SENT' ? '已同步候选确认状态。' : '候选确认通知尚未完成，不影响已保存版本。' }}</p>
            <p v-if="state.notificationError">{{ state.notificationError }}</p>
            <button class="resume-small" :disabled="state.notificationWorking" @click="ai.checkNotification()">检查通知</button>
            <button v-if="state.notification?.state !== 'SENT'" class="resume-small" :disabled="state.notificationWorking" @click="ai.checkNotification(true)">仅重试通知</button>
          </div>
        </div>
        <section v-if="ai.preview.state.target" class="resume-candidate-preview" aria-label="候选临时预览">
          <h4>候选临时 PDF · 未保存</h4><p class="resume-note">仅用于检查候选排版；不会替换正式预览，也不能作为正式 PDF 下载。</p>
          <button class="resume-secondary" :disabled="ai.preview.state.working" @click="ai.preview.generate()">{{ ai.preview.state.working ? '正在编译候选…' : '生成或检查候选临时预览' }}</button>
          <p v-if="ai.preview.state.error" class="resume-error" role="alert">{{ ai.preview.state.error }}</p>
          <iframe v-if="ai.preview.state.url" :src="`${ai.preview.state.url}#toolbar=0&view=FitH`" title="候选临时 PDF 预览（未保存）" />
        </section>
      </div>
      <div>
        <h3>质量评分</h3><p class="resume-hint">绑定已保存的简历修订、事实和岗位。资料变化后需重新评分；优化建议仍进入候选确认流程。</p>
        <div class="resume-inline-actions"><button class="resume-secondary" :disabled="!state.capabilities?.scoresReady || !ai.scoreInputReady || state.dirty || state.scoreWorking" @click="ai.createScore()">{{ state.scoreWorking ? '正在评分…' : '评分或重试本次请求' }}</button><button v-if="state.score" class="resume-small" :disabled="state.scoreWorking" @click="ai.checkScore()">检查评分状态</button><button v-if="state.score" class="resume-small" :disabled="!state.capabilities?.scoresReady || !ai.scoreInputReady || state.dirty || state.scoreWorking" @click="ai.createScore(true)">重新评分</button></div>
        <p v-if="state.scoreError" class="resume-error" role="alert">{{ state.scoreError }}</p>
        <p v-if="state.score && !ai.scoreCurrent" class="resume-note">此评分未完成、已过期或不对应当前内容，不能作为当前评分或优化依据。</p>
        <div v-if="state.score?.report" class="resume-score-report">
          <h4>{{ ai.scoreCurrent ? '当前参考分' : '旧参考分（已过期）' }}：{{ state.score.report.overall }} / 100</h4>
          <p class="resume-hint">修订 {{ state.score.report.binding.revision.slice(0, 8) }} · 岗位 {{ state.score.report.binding.targetId }} · 岗位修订 {{ state.score.report.binding.targetRevision }}</p>
          <article v-for="(dimension, index) in state.score.report.dimensions" :key="index"><strong>{{ dimension.label }}：{{ dimension.score }}</strong><p>{{ dimension.reason }}</p></article>
          <h4>优化建议</h4><article v-for="(suggestion, index) in state.score.report.suggestions" :key="index"><p>{{ suggestion }}</p><button class="resume-small" :disabled="!ai.scoreCurrent" @click="ai.useSuggestion(index)">填入候选优化需求</button></article>
        </div>
      </div>
    </div>
  </section>
</template>
<style scoped>
.resume-ai-columns { display: grid; grid-template-columns: 1fr 1fr; gap: 28px; }
.resume-ai-columns > div { min-width: 0; } h3 { margin-top: 16px; } h4 { margin: 18px 0 8px; } p, li { line-height: 1.7; overflow-wrap: anywhere; }
details { margin: 16px 0; } summary { cursor: pointer; } .resume-inline-actions { margin: 14px 0; }
.resume-score-report article { border-top: 1px solid #dce6e7; padding: 12px 0; }
.resume-candidate-preview iframe { width: 100%; height: 600px; margin-top: 16px; border: 2px dashed #bd9758; }
@media(max-width: 1000px) { .resume-ai-columns { grid-template-columns: 1fr; } }
</style>
