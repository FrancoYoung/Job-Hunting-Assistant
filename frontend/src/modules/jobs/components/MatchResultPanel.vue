<script setup lang="ts">
import { computed, ref, watchPostEffect } from 'vue'
import type { MatchView } from '../model/matching'
import RequirementEvidenceList from './RequirementEvidenceList.vue'
const props = defineProps<{ view: MatchView }>()
defineEmits<{ supplement: [requirementKey: string] }>()
const result = computed(() => props.view.state === 'ready' ? props.view.result : null)
const assessed = computed(() => result.value?.items.filter(item => item.status !== 'UNKNOWN').length ?? 0)
const panel = ref<HTMLElement | null>(null)
function reveal() {
  panel.value?.focus({ preventScroll: true })
  panel.value?.scrollIntoView({ block: 'start' })
}
// Wait until Vue has inserted the result and any saved-target notice above it.
watchPostEffect(() => {
  if (props.view.state === 'ready' || props.view.state === 'error') reveal()
})
defineExpose({ reveal })
</script>

<template>
  <section ref="panel" id="jobs-match-result" tabindex="-1" class="match-panel" aria-labelledby="jobs-match-title" :aria-busy="view.state === 'loading'">
    <h2 id="jobs-match-title">岗位要求与经历证据</h2>
    <p v-if="view.state === 'idle'" role="status">尚未分析。选择目标岗位并确认个人经历后，可逐项查看匹配依据和下一步建议。</p>
    <p v-else-if="view.state === 'loading'" role="status">{{ view.message || '正在核对岗位要求和经历证据…' }}</p>
    <p v-else-if="view.state === 'error'" role="alert">{{ view.message }}</p>
    <template v-else-if="result">
      <p v-if="view.state === 'ready' && view.stale" role="alert" class="stale">资料或岗位要求已变化，以下为旧结果，请重新分析。</p>
      <div v-if="result.status === 'CALCULATED' && assessed" class="metrics">
        <div><span>有证据支持的能力匹配度</span><strong>{{ result.score?.toFixed(1) }}<small> / 100</small></strong></div>
        <div><span>可核对证据覆盖率</span><strong>{{ result.evidenceCoverage?.toFixed(1) }}<small>%</small></strong></div>
      </div>
      <p v-else-if="result.items.length" role="status">暂无法判断匹配度。{{ result.items.length }} 项要求都需要补充或核对经历，请先查看下方说明。</p>
      <p v-else role="status">暂无可计算的技能要求。请补充或核对目标岗位要求。</p>
      <p v-if="assessed && assessed < result.items.length" role="status">已判断 {{ assessed }} / {{ result.items.length }} 项。其余要求缺少明确证据，暂未得分，可补充后重新分析。</p>
      <p class="explanation">匹配度不代表录用概率。缺少证据不代表不会，学历、城市等条件需另行核对。</p>
      <p v-if="result.rejectedEvidence.length" role="status">有 {{ result.rejectedEvidence.length }} 条证据引用未通过校验，未纳入匹配判断。</p>
      <RequirementEvidenceList :items="result.items" @supplement="$emit('supplement', $event)" />
      <details class="basis">
        <summary>查看分析依据版本</summary>
        <dl>
          <dt>档案修订</dt><dd>{{ result.profileRevision }}</dd>
          <dt>目标修订</dt><dd>{{ result.targetRevision }}</dd>
          <dt>计算规则</dt><dd>{{ result.rule.version }}（核心 {{ result.rule.corePercent }}%，加分 {{ result.rule.bonusPercent }}%）</dd>
          <dt>证据规范化</dt><dd>{{ result.normalizationVersion }}</dd>
        </dl>
      </details>
    </template>
  </section>
</template>

<style scoped>
.match-panel { scroll-margin-top: 64px; }
.match-panel:focus-visible { outline: 2px solid var(--detail-accent, #2056be); outline-offset: 3px; }
.match-panel:not(.jobs-glass-card) { margin-top: 24px; border: 1px solid #dce7e3; padding: 24px; border-radius: 14px; background: #fff; }
h2 { margin: 0 0 18px; font-size: 21px; }
.metrics { display: flex; flex-wrap: wrap; gap: 20px 48px; }
.metrics span { display: block; color: var(--detail-muted, #536963); font-size: 14px; }
.metrics strong { display: block; margin-top: 8px; color: var(--detail-accent, #235a48); font-size: 32px; font-variant-numeric: tabular-nums; }
.metrics small { font-size: 15px; font-weight: 400; }
.explanation { color: var(--detail-muted, #536963); line-height: 1.7; margin: 20px 0; }
.stale { background: #fff2d8; color: #6f4d00; padding: 12px; border-radius: 8px; }
.jobs-glass-card > p[role="alert"]:not(.stale) { color: #923f36; }
.basis { margin-top: 20px; color: var(--detail-muted, #536963); overflow-wrap: anywhere; }
summary { cursor: pointer; }
dl { display: grid; grid-template-columns: auto 1fr; gap: 8px 16px; }
dd { margin: 0; }
summary:focus-visible { outline: 3px solid var(--detail-accent, #397e6f); outline-offset: 3px; }
@media (max-width: 600px) { .match-panel:not(.jobs-glass-card) { padding: 16px; } dl { display: block; } dd { margin: 4px 0 12px; } }
</style>
